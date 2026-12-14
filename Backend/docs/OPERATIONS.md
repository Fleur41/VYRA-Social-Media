# Operations runbook (backend)

## Monitoring

**Health.** `GET /api/v1/health/live/` (process up) and `GET /api/v1/health/ready/` (Postgres and Redis reachable; 503 otherwise). Point the load balancer at `ready`.

**Metrics.** `GET /metrics` with `Authorization: Bearer $METRICS_TOKEN` when `METRICS_ENABLED=true`. With several uvicorn workers set `PROMETHEUS_MULTIPROC_DIR` to an empty directory that's cleared when the container starts.

| Metric | Labels |
|---|---|
| `vyra_http_requests_total` | `method`, `route` (URL name, never the raw path), `status` |
| `vyra_http_request_duration_seconds` | `method`, `route` |

Suggested alerts:

| Alert | Condition |
|---|---|
| Error rate | 5xx > 1% of requests for 5 minutes |
| Latency | p95 of `vyra_http_request_duration_seconds` > 1 s for 10 minutes (reads should sit well under 500 ms) |
| Readiness | any instance failing `health/ready` for 2 minutes |
| Celery | queue length growing for 15 minutes, or no beat heartbeat (e.g. no `expire_data_exports` run in 25 h) |
| AI budget | AURI 429/503 rate rising (quota or global budget reached) |
| Database | connections > 80% of max, disk > 80%, replication lag |

**Errors.** Sentry when `SENTRY_DSN` is set. Events carry the release (`APP_RELEASE`), environment and request id, and no personal data (ADR-028). Logs are one line per event (`LOG_FORMAT=json` in production) with `request_id`, which is also returned in the `X-Request-ID` header; ask users for it when they report a problem.

**Product numbers.** Anonymous daily totals in the admin (Product analytics) or `GET analytics/daily/` (staff with two-factor). Roll-ups run at 00:20 UTC for the day before; if beat was down, rerun with `python manage.py analytics_rollup --date YYYY-MM-DD [--until YYYY-MM-DD]`. Live counters (active users, translations, visual searches, Google/Apple sign-ins, deletions) are copied in every 5 minutes; a missing day of `active_users` means the worker or Redis was down that day and can't be rebuilt.

**Translation (LibreTranslate).** Start it locally with `docker compose --profile translation up -d libretranslate`. In `.env`, set `TRANSLATION_PROVIDER=libretranslate` and `LIBRETRANSLATE_URL=http://libretranslate:5000` (`http://localhost:5055` when Django runs outside Docker). The first start downloads over 1 GB of models; if the connection drops, restart the service and it fetches the missing ones. It used about 3 GB of memory with all eight languages loaded. On a laptop, short texts took under 2 seconds and 4,900 characters under 3. When it's down, the API returns 503 `translation_unavailable`.

**Live video (LiveKit).** Start it locally with `docker compose --profile live up -d livekit`. In `.env`, set `LIVE_PROVIDER=livekit`, `LIVEKIT_URL=ws://localhost:7880`, `LIVEKIT_API_URL=http://livekit:7880`, `LIVEKIT_API_KEY=vyra-dev` and the `LIVEKIT_API_SECRET` from `docker-compose.yml` (local only). If Django runs outside Docker, leave `LIVEKIT_API_URL` empty and start LiveKit with `LIVEKIT_WEBHOOK_URL=http://host.docker.internal:8000/api/v1/live/webhooks/livekit/`. Other devices can't watch this local server. Log lines to watch: `livekit_call_failed` (a stream may not have been closed) and `live_participant_refused` or `live_stale_room_closed` (an old token was used and stopped).

**Calls (TURN relay).** Start it locally with `docker compose --profile turn up -d coturn`. In `.env`, set `TURN_URLS=turn:127.0.0.1:3478?transport=udp,turn:127.0.0.1:3478?transport=tcp` and the `TURN_SECRET` from `docker-compose.yml` (local only). Only apps on this computer can use it, and both callers need it. If calls connect on Wi-Fi but not on mobile data, check TURN first: `calls/ice-servers/` should say `turn_configured: true`, and the server clocks must agree, because credentials carry an expiry time.

**Media on S3, locally.** `docker compose --profile s3 up -d s3` starts SeaweedFS, an S3-compatible server, with the key in `deploy/dev/seaweedfs-s3.json`. Create the bucket once (any S3 client, endpoint `http://localhost:8333`), then in `.env` set `USE_S3=true`, `AWS_STORAGE_BUCKET_NAME=vyra-media`, `AWS_S3_REGION_NAME=us-east-1`, `AWS_S3_ENDPOINT_URL=http://s3:8333`, `AWS_S3_PUBLIC_ENDPOINT_URL=http://localhost:8333`, `AWS_ACCESS_KEY_ID=vyra-dev`, `AWS_SECRET_ACCESS_KEY=local-dev-only-s3-secret`, and recreate `api` and `worker`. For the emulator, also `adb reverse tcp:8333 tcp:8333`. Media uploaded before the switch stays on local disk and won't show. `AWS_S3_PUBLIC_ENDPOINT_URL` is for any setup where the server reaches the storage at a private address: links are signed for the public one. Links use signature version 4, which every AWS region accepts.

**Email, locally.** `docker compose --profile mail up -d mail` starts Mailpit, which catches every email; read them at http://localhost:8125. In `.env`: `EMAIL_BACKEND=django.core.mail.backends.smtp.EmailBackend`, `EMAIL_HOST=mail`, `EMAIL_PORT=1025`, `EMAIL_USE_TLS=false`.

**Push (Firebase).** In `.env`, set `PUSH_PROVIDER=fcm`, `FCM_PROJECT_ID` and `FCM_SERVICE_ACCOUNT_FILE` (the service account JSON, kept outside the repo and readable only by the server; in Docker, mount it and use the path inside the container). Use a separate Firebase project per environment. `push_sent` log lines show sent, failed and pruned counts; `fcm_send_failed status=400` means Firebase rejected the message, 401 or 403 the credentials or project.

## After a deploy

1. `health/ready` is 200 on every instance.
2. Sentry: no new issue types for the release.
3. Dashboards: 5xx rate and p95 latency back to their usual level.
4. A test account can sign in, load the feed, send a message and receive a push.

## Backups and restore

- **Primary:** the managed database's point-in-time recovery (keep at least 7 days).
- **Second copy:** `scripts/backup_db.sh` daily from a scheduled job, with `BACKUP_S3_URI` pointing at a versioned, encrypted bucket in a different account or region. A bucket lifecycle rule deletes copies (and old versions) after 35 days.
- **Retention is a promise:** the account-deletion page tells people their data leaves backups within `BACKUP_RETENTION_DAYS` (35) and logs within `LOG_RETENTION_DAYS` (30). If you change the lifecycle rule, PITR window or log retention, change those settings to match. Monthly long-term copies would break the promise unless deleted accounts are scrubbed from them.
- **Media:** S3 versioning (and cross-region replication if required). Media isn't in the database dumps.
- **Restore drill:** monthly, run `scripts/restore_drill.sh` against a staging or restore server (`DRILL_STRICT=0` if the source is taking writes). Record the date and duration; the drill proves the dumps are usable and tells you how long a restore takes.

Restoring production (data loss or corruption):

1. Declare an incident. Put the API in maintenance (scale API, workers and beat to zero).
2. Prefer point-in-time recovery to just before the problem. Otherwise pick the dump: `aws s3 cp s3://.../vyra-<stamp>.dump .` plus its `.sha256`.
3. `PGDATABASE=vyra RESTORE_CONFIRM=vyra scripts/restore_db.sh vyra-<stamp>.dump` (checksum verified; one transaction).
4. `python manage.py migrate` with the image that matches the dump's schema, then roll forward.
5. Bring back beat last. Everything written after the backup is lost; say so in the incident notes.

## Rotating secrets

| Secret | How | Effect |
|---|---|---|
| `JWT_SIGNING_KEY` | Set a new value, redeploy | Every access and refresh token becomes invalid: everyone signs in again. Do it after a suspected leak. |
| `DJANGO_SECRET_KEY` | Set a new value, redeploy | Password-reset links, signed download and export links and admin sessions stop working. JWTs are unaffected when `JWT_SIGNING_KEY` is separate. |
| `TWO_FACTOR_ENCRYPTION_KEY` | Don't, unless it leaked | Stored authenticator secrets can't be decrypted: everyone with 2FA must have it reset in the admin and set it up again. Without this key set, the same happens when `DJANGO_SECRET_KEY` changes. |
| `METRICS_TOKEN` | Update the API and Prometheus together | Scrapes fail in between. |
| `TURN_SECRET` | Update coturn and the API together | Calls in setup fail during the switch; credentials are short-lived. |
| `LIVEKIT_API_SECRET`, `ANTHROPIC_API_KEY`, FCM service account, SMTP, S3 keys | Create the new credential at the provider, deploy it, then revoke the old one | No downtime when done in that order. |
| Database password | Add the new password (or user), deploy, then remove the old one | — |

Spam: the admin's **Spam signals** shows which rules stop whom (no text is stored); five stops in a day files an automatic report on the account. Add scam domains and phrases under **Blocked terms** (they apply within 5 minutes). If a rule stops real people, raise its `ANTISPAM_*` setting, or set `ANTISPAM_ENABLED=false` in an emergency.

Lost authenticator and recovery codes: confirm the person's identity, then a superuser uses the "Reset two-factor" action in the admin (Two-factor devices); they set it up again at their next sign-in. Recorded as `two_factor_disabled`.

Signing out one person (lost phone): staff can suspend and lift, or the person uses "Sign out everywhere" (`auth/logout-all/`), which also changes their session version.

## Common incidents

| Symptom | Check |
|---|---|
| 503 `ai_unavailable` from AURI | `AURI_PROVIDER`/key; provider status page; global budget reached (`AURI_GLOBAL_DAILY_TOKENS`) |
| 503 `live_unavailable` | `LIVE_PROVIDER`, `LIVEKIT_*`, LiveKit status |
| Videos stuck "processing" | Worker running? ffmpeg present? Queue length; worker `/tmp` disk |
| No pushes | `PUSH_PROVIDER=fcm`, service account, worker logs for `push_` lines |
| Everyone getting 429 | A proxy not forwarding the client IP (`--proxy-headers`, load balancer `X-Forwarded-For`), or Redis cleared and refilled by a retry storm |
| Exports never ready | Worker logs `data_export_failed` (the export row shows the exception type only) |
| Scheduled jobs running twice | More than one beat process |

## Load testing (staging only)

```
LOADTEST_PASSWORD=... python manage.py seed_loadtest --users 200 --staging
pip install -r requirements/load.txt
LOADTEST_PASSWORD=... LOADTEST_USERS=200 locust -f loadtest/locustfile.py --host https://staging... \
    --users 200 --spawn-rate 10 --run-time 10m --headless
python manage.py seed_loadtest --delete --staging
```

Raise `THROTTLE_LOGIN` (and `THROTTLE_USER`) on staging for the run, since every simulated user comes from one IP. Targets: p95 < 500 ms for reads, < 1 s for writes, error rate < 1%. A local smoke run (50 users, laptop, Docker Postgres) on 2026-12-04 had 0 failures and a 49 ms overall p95; that checks the script, not capacity.
