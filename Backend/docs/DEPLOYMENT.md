# Deployment plan (backend)

The backend is one Docker image (`Backend/Dockerfile`) run as three kinds of process, plus managed services. Nothing here is tied to one cloud; the "Choose" column lists what has to be decided.

## Topology

```
 Android app ──HTTPS/WSS──► Load balancer (TLS, HTTP→HTTPS, WebSocket upgrade)
                                  │
                     ┌────────────┴────────────┐
                     ▼                         ▼
               API × N (uvicorn)          API × N  ...      ◄── Prometheus scrapes /metrics
                     │  Postgres, Redis, S3, providers
     ┌───────────────┼──────────────────┬───────────────────┐
     ▼               ▼                  ▼                   ▼
 PostgreSQL 17    Redis 7         Celery worker × N    Celery beat × 1 (exactly one)
 (managed, PITR)  (managed)       (video, export, push) (schedules)

 External: S3-compatible bucket (private), FCM, LiveKit, coturn (TURN), Anthropic, translation, Sentry, SMTP
```

| Component | Requirement | Choose |
|---|---|---|
| API | `uvicorn config.asgi:application --workers 3 --proxy-headers` (the image default). Stateless; scale horizontally. Load balancer must allow WebSocket upgrades on `/ws/` and idle timeouts ≥ 60 s for SSE/WebSockets. | host (e.g. a container platform or VMs) |
| Worker | `celery -A config worker -l info`. Needs ffmpeg (in the image) and enough disk in `/tmp` for video processing and export archives. | size by video volume |
| Beat | `celery -A config beat -l info`. **One instance only**, or tasks run twice. | — |
| PostgreSQL 17 | Needs the `pg_trgm` extension (created by migration `search/0002`). Managed, encrypted at rest, point-in-time recovery on, daily `scripts/backup_db.sh` as a second copy. Add PgBouncer at scale. | provider |
| Redis 7 | Cache, throttles, quotas, Channels layer, Celery broker. Persistence not required; a restart loses in-flight tasks and rate counters only. | provider |
| Object storage | Private bucket, `USE_S3=true`, versioning on, encryption on, no public ACLs. | provider |
| LiveKit | Cloud or self-hosted; `LIVE_PROVIDER=livekit`. | provider |
| TURN | coturn on its own server, from `deploy/coturn/turnserver.conf.example` (`static-auth-secret` = `TURN_SECRET`). Never with default settings: they let users reach the private network. | host |

## Environment

Every variable is in `.env.example`. Production must set at least:

- `DJANGO_SETTINGS_MODULE=config.settings.prod`
- `DJANGO_SECRET_KEY`, `JWT_SIGNING_KEY` (different, 50+ random characters each)
- `DJANGO_ALLOWED_HOSTS`, `CSRF_TRUSTED_ORIGINS`
- `DATABASE_URL`, `REDIS_URL`
- `USE_S3=true`, `AWS_STORAGE_BUCKET_NAME`, region/endpoint, credentials (prefer an instance role over keys)
- `EMAIL_BACKEND=django.core.mail.backends.smtp.EmailBackend`, `EMAIL_HOST*`, `DEFAULT_FROM_EMAIL` on the real domain
- Providers as they're ready: `PUSH_PROVIDER=fcm`, `AURI_PROVIDER=anthropic`, `LIVE_PROVIDER=livekit`, `TRANSLATION_PROVIDER`, `TURN_*`
- `SUPPORT_EMAIL`, `BACKUP_RETENTION_DAYS`, `LOG_RETENTION_DAYS` (shown to users on the deletion page)
- `SENTRY_DSN`, `SENTRY_ENVIRONMENT=production`, `APP_RELEASE=<git sha>`
- `METRICS_ENABLED=true`, `METRICS_TOKEN` (32+ characters), `PROMETHEUS_MULTIPROC_DIR` (empty dir, cleared on start)
- `LOG_FORMAT=json`

Secrets come from the platform's secret store, never from a file in the image. `.dockerignore` keeps `.env` out of builds.

`manage.py check --deploy --fail-level WARNING` must pass with the production environment; `common/tests/test_deploy_checks.py` proves the settings themselves pass.

## Release steps

1. CI is green on `main` (lint, migrations, schema, tests on Postgres, pip-audit, bandit).
2. Build the image, tag it with the git SHA, push to the registry.
3. **Back up** (`scripts/backup_db.sh`) if the release has migrations.
4. Run migrations once, as a one-off task with the new image: `python manage.py migrate`. Migrations must stay backwards compatible with the previous release (add columns nullable, backfill, then tighten in a later release), because old and new API instances overlap during the rollout.
5. Roll out API instances (rolling, health-checked on `/api/v1/health/ready/`), then workers, then restart beat.
6. Watch Sentry and the dashboards for 15 minutes (OPERATIONS.md, "After a deploy").

Rollback: redeploy the previous image. If a migration must be undone, `migrate <app> <previous>` only when it's reversible and no new data depends on it; otherwise restore from backup (OPERATIONS.md).

## Environments

| | Staging | Production |
|---|---|---|
| Data | Synthetic only (`seed_loadtest --staging`), never copies of production | Real |
| Providers | Real test projects (FCM test app, LiveKit test project, AI key with a low budget) | Real |
| API docs | `PUBLIC_API_DOCS=true` allowed | Staff-only |
| Load tests | Yes (`loadtest/locustfile.py`, throttles raised) | Never |

## Before the first public launch

- [ ] Domain, TLS certificates, HSTS (turn on `SECURE_HSTS_PRELOAD` only once the domain is final)
- [ ] Production bucket, backups bucket (versioned, encrypted, lifecycle rule) and a first restore drill
- [ ] Sentry project, Prometheus/Grafana dashboards and alerts (OPERATIONS.md)
- [ ] FCM project and service account; LiveKit project; coturn; AI key with `AURI_GLOBAL_DAILY_TOKENS` set
- [ ] SMTP provider with SPF, DKIM and DMARC on the sending domain
- [ ] Privacy policy and terms published (Anthropic, LiveKit and other processors disclosed; age rules described)
- [ ] Each document's current version added in the admin (Legal documents) so sign-up records acceptance; `EMAIL_VERIFY_URL` and `PASSWORD_RESET_URL` set to App Links or to `https://<host>/account/verify-email/` and `https://<host>/account/reset-password/` (many mail apps don't open `vyra://` links; `check --deploy` warns, vyra.W004)
- [ ] `SUPPORT_EMAIL` set to a monitored inbox; `BACKUP_RETENTION_DAYS` and `LOG_RETENTION_DAYS` match the real backup lifecycle rule and log retention (they're shown on `/account/delete/`)
- [ ] Moderators named, staff accounts with strong passwords and two-factor set up (`/admin/2fa/`); admin reachable only over HTTPS, ideally limited with `ADMIN_ALLOWED_NETWORKS` and moved with `ADMIN_URL`
- [ ] `TRUSTED_PROXY_COUNT` set to the number of proxies in front of the API (1 behind a single load balancer), so rate limits and audit IPs see real client addresses
- [ ] `TWO_FACTOR_ENCRYPTION_KEY` set (its own random value, stored with the other secrets)
- [ ] Sign in with Google / Apple (optional): `GOOGLE_OAUTH_CLIENT_IDS` (the **web** OAuth client id, which the Android app passes to Credential Manager as `serverClientId` and Google puts in the token; the Android client, with the package name and signing SHA-1, must also exist in the same project but isn't listed here) and `APPLE_CLIENT_IDS` (bundle or service ids); leave empty to hide the buttons
- [ ] Anti-spam: seed known scam domains as Blocked terms in the admin; review `ANTISPAM_*` limits
- [ ] Analytics: optionally set `ANALYTICS_SALT` (its own random value) so rotating `DJANGO_SECRET_KEY` doesn't recount people already counted that day
- [ ] coturn uses the `denied-peer-ip` list from `deploy/coturn/turnserver.conf.example`, runs on its own server, and has TLS on 443; test a call between two phones on different mobile networks
- [ ] LiveKit webhook set to `https://<api host>/api/v1/live/webhooks/livekit/`, signed with the same API key as `LIVEKIT_API_KEY`; end a test live and check that everyone is disconnected
- [ ] Translation: choose a provider after native speakers check Swahili, Hindi and Arabic; LibreTranslate was poor on short Swahili and Hindi text (ADR-010)
- [ ] Load test on staging at the expected launch traffic, with targets met
