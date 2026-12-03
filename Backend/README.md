# VYRA backend

*Your world. Your people. Your vibe.* This is the Django REST Framework API for the VYRA Android app.

- **API reference:** [`docs/API.md`](docs/API.md). The live Swagger UI is at `/api/v1/docs/`.
- **Architecture decisions:** [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md)
- **Privacy checklist:** [`docs/PRIVACY.md`](docs/PRIVACY.md)
- **Deployment plan:** [`docs/DEPLOYMENT.md`](docs/DEPLOYMENT.md); **runbook** (monitoring, backups, secret rotation): [`docs/OPERATIONS.md`](docs/OPERATIONS.md)
- **Google Play data safety:** [`docs/PLAY_DATA_SAFETY.md`](docs/PLAY_DATA_SAFETY.md)

## Layout
```
Backend/
├── config/            settings (base/dev/test/prod), urls, celery, wsgi/asgi
├── common/            base models, error schema, pagination, validators, health,
│                      deploy checks, observability (Sentry, metrics), seed_loadtest
├── apps/
│   ├── accounts/      users, auth/JWT, settings, profiles, security events
│   ├── social_graph/  follow / requests / block / mute / close friends
│   ├── posts/         media upload, posts, reposts, hashtags, feed
│   ├── interactions/  likes, comments, replies, saved, hide
│   ├── notifications/ in-app notifications
│   ├── moderation/    reports
│   ├── reels/         reels feed, original audio and sound attribution
│   ├── stories/       24h stories, tray, viewers, reactions
│   ├── translation/   provider-agnostic translation, cache, feedback
│   ├── downloads/     creator-permitted downloads, long-press actions
│   ├── visual_search/ "find similar" (perceptual-hash MVP)
│   ├── messaging/, calls/, auri/, missions/, communities/, opportunities/, live/
│   └── data_export/   "Download your data" ZIP archives
├── docs/              API, ARCHITECTURE, PRIVACY, DEPLOYMENT, OPERATIONS, PLAY_DATA_SAFETY, openapi.yml
├── scripts/           backup_db.sh, restore_db.sh, restore_drill.sh
├── loadtest/          locustfile.py (staging only)
└── requirements/      base.txt, dev.txt, load.txt
```

## Run locally

**Option A: Docker (Postgres, Redis, API, worker, beat)**
```bash
cd Backend
cp .env.example .env          # then set DJANGO_SECRET_KEY and JWT_SIGNING_KEY
docker compose up --build     # project "vyra"; API :8000, Postgres :5433, Redis :6380
docker compose exec api python manage.py createsuperuser
```

**Option B: local virtualenv**
```bash
cd Backend
python3 -m venv .venv && source .venv/bin/activate
pip install -r requirements/dev.txt
cp .env.example .env          # defaults point at the compose Postgres on :5433
python manage.py migrate
python manage.py runserver
```
The Android emulator reaches your machine at `http://10.0.2.2:8000/api/v1/`.

## Tests and quality
```bash
pytest                                  # uses config.settings.test (SQLite in memory by default)
DATABASE_URL=postgres://vyra:vyra@localhost:5433/vyra pytest   # against Postgres
ruff check . && ruff format --check .
python manage.py spectacular --validate --fail-on-warn --file docs/openapi.yml
```
CI (`.github/workflows/backend.yml`) runs lint, a migration check, schema validation, tests on PostgreSQL 17, `pip-audit` and `bandit`.
The suite includes production-settings checks (`check --deploy`), an anonymous-access test over every route, and N+1 query tests for list endpoints.

## Media processing
Video processing needs `ffmpeg`/`ffprobe`. They're included in the Docker image; locally, install them with `brew install ffmpeg`.
To fingerprint media uploaded before visual search existed, run `python manage.py backfill_fingerprints`.

## Environment variables
See [`.env.example`](.env.example). Never commit `.env`. Production uses `config.settings.prod` and must set
`DJANGO_SECRET_KEY`, `JWT_SIGNING_KEY`, `DATABASE_URL`, `DJANGO_ALLOWED_HOSTS`, `REDIS_URL`, the SMTP settings and the `USE_S3=true` bucket settings.
