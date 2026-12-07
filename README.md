# VYRA

*Your world. Your people. Your vibe.* VYRA is a social app for posts, stories, reels, messages,
calls, live, communities and opportunities, with **AURI**, an AI companion that helps people
create, learn and make progress through missions. AURI suggests; people decide.

| Part | Folder | Status |
|---|---|---|
| Backend API (Django REST Framework) | [`Backend/`](Backend/) | built and tested; see [`IMPLEMENTATION_STATUS.md`](IMPLEMENTATION_STATUS.md) |
| Android app (Kotlin, Jetpack Compose) | [`Mobile/`](Mobile/) | in progress: foundation, sign-up and sign-in; see [`Mobile/README.md`](Mobile/README.md) |

## Architecture

```mermaid
flowchart LR
    app["Android app<br/>Kotlin · Compose"]
    web["Browser<br/>account deletion · email confirm · admin"]

    subgraph vyra["VYRA backend"]
        api["Django REST API<br/>/api/v1 · JWT"]
        ws["WebSockets<br/>Channels on uvicorn"]
        worker["Celery workers + beat<br/>push · media · exports · clean-up"]
    end

    pg[("PostgreSQL<br/>primary data")]
    redis[("Redis<br/>cache · throttles · queue · channel layer")]
    s3[("Object storage<br/>private bucket · signed URLs")]

    ai["AI provider<br/>Anthropic"]
    tr["Translation provider"]
    fcm["FCM push"]
    lk["LiveKit SFU<br/>live video"]
    turn["TURN<br/>call relay"]
    smtp["SMTP email"]

    app -- HTTPS --> api
    app -- WSS --> ws
    app -- signed URL --> s3
    app -- WebRTC --> turn
    app -- WebRTC --> lk
    web -- HTTPS --> api
    api --> pg & redis & s3
    ws --> redis
    worker --> pg & redis & s3
    api -- AURI streaming --> ai
    api --> tr
    api -- room tokens --> lk
    worker --> fcm & smtp
    fcm -. notifications .-> app
```

- **One identity:** Django issues the JWTs; there's no second auth system (ADR-001).
- **Server-side authorization everywhere:** the app is untrusted; hidden things return 404.
- **Media never passes through public URLs:** private bucket, signed links that expire.
- **Calls and live don't run through Django:** Django signals and issues tokens; media goes
  peer-to-peer, through TURN, or through the LiveKit SFU.
- **Every paid provider is optional:** off by default, with an honest "unavailable" answer until
  it's configured.

## Documentation

| Topic | Document |
|---|---|
| Backend setup, tests, environment | [`Backend/README.md`](Backend/README.md) |
| API endpoints (OpenAPI in `Backend/docs/openapi.yml`) | [`Backend/docs/API.md`](Backend/docs/API.md) |
| Architecture decisions (ADRs) | [`Backend/docs/ARCHITECTURE.md`](Backend/docs/ARCHITECTURE.md) |
| Threat model | [`Backend/docs/THREAT_MODEL.md`](Backend/docs/THREAT_MODEL.md) |
| AI permission matrix | [`Backend/docs/AI_PERMISSIONS.md`](Backend/docs/AI_PERMISSIONS.md) |
| Media permission matrix | [`Backend/docs/MEDIA_PERMISSIONS.md`](Backend/docs/MEDIA_PERMISSIONS.md) |
| Privacy checklist | [`Backend/docs/PRIVACY.md`](Backend/docs/PRIVACY.md) |
| Google Play data safety and submission list | [`Backend/docs/PLAY_DATA_SAFETY.md`](Backend/docs/PLAY_DATA_SAFETY.md) |
| Deployment plan and launch checklist | [`Backend/docs/DEPLOYMENT.md`](Backend/docs/DEPLOYMENT.md) |
| Operations runbook | [`Backend/docs/OPERATIONS.md`](Backend/docs/OPERATIONS.md) |
| Roadmap and cost control | [`Backend/docs/ROADMAP.md`](Backend/docs/ROADMAP.md) |

## Quick start (backend)

```bash
cd Backend
cp .env.example .env          # set DJANGO_SECRET_KEY and JWT_SIGNING_KEY
docker compose up --build     # API, worker, beat, PostgreSQL (:5433), Redis (:6380)
```

Then open the API docs at `http://localhost:8000/api/v1/docs/`. Details, a virtualenv setup and the
test commands are in [`Backend/README.md`](Backend/README.md).
