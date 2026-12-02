# VYRA: implementation status

_Last updated: 2026-12-02 (Phase 4 backend)_

## Backend (Django REST Framework), `Backend/`

### ✅ Phase 1: foundation
- Django 6.1 project with split settings (dev/test/prod), env-based config and `.env.example`
- PostgreSQL configuration, Redis cache and Celery (worker and beat), Docker Compose stack
- JWT auth: register, login (username or email), refresh rotation and blacklist, logout, logout-all, password change and reset, server-side revocation
- Consistent error schema, request IDs, structured logs, health and readiness endpoints, OpenAPI and Swagger docs
- CI: ruff, migration check, schema validation, pytest on PostgreSQL, pip-audit

### ✅ Phase 2: social MVP (backend)
- Profiles, settings, avatar upload (EXIF stripped), account deletion, security audit log
- Follow, private follow requests, remove follower, block, mute, close friends
- Two-step media upload, posts (public/followers/close friends), edit, delete, archive, reposts with attribution, hashtags
- Home feed (following and own, cursor-paginated), profile grid, hashtag feed
- Likes, threaded comments, saved posts, "not interested"
- In-app notifications with per-type preferences
- Reports for posts, comments and users, with admin review actions
- 65 tests passing at the end of Phase 2
- Docker stack checked end to end: API, Postgres, Redis throttling, Celery worker and beat

### ✅ Phase 3: global media (backend)
- Video processing in Celery (ffprobe/ffmpeg): duration, dimensions, audio detection, thumbnails; unprocessed media visible only to its author
- Reels (`Post.kind = reel`), a reels feed, original audio extraction, sound reuse with attribution and creator controls
- Stories with 24-hour expiry enforced on read, a purge task, the tray, viewers, reactions and close-friends audience
- Translation provider abstraction (LibreTranslate, Google v2, disabled), a hash-keyed cache, feedback and a supported-languages endpoint
- Creator-permitted downloads with signed, expiring links and an audit log; audio-only export rules; the long-press action sheet endpoint
- Visual search MVP: perceptual-hash "Find similar" from a post or an uploaded image (not stored)
- 121 tests passing on PostgreSQL 17 and on SQLite

### ✅ Phase 4: messaging, real time, push, calls (backend)
- WebSocket gateway (Django Channels, uvicorn, Redis channel layer) with JWT auth, per-user groups and after-commit event fan-out
- Direct and group chats, message requests, replies, reactions, unsend, delete for me, clear chat, mute, mutual read receipts, idempotent sends
- Attachments (images with EXIF stripped, video, documents) and voice notes, served to members only
- Live events: new and unsent messages, reactions, read state, typing
- Push: device registration and an FCM HTTP v1 provider (`disabled` by default), privacy-safe payloads, token pruning
- Calls: call state, a WebRTC signaling relay, short-lived TURN credentials, missed-call expiry; media is peer-to-peer
- User-triggered message translation (members only; the cache is deleted on unsend)
- Docker image now uses static ffmpeg binaries and uvicorn; verified end to end in Docker
- 161 tests passing on PostgreSQL 17 and on SQLite

### Known limitations
- Videos aren't transcoded yet (no HLS or renditions); they're served as uploaded.
- Story replies as DMs aren't wired yet; stories support emoji reactions for now.
- Translation needs a provider configured (`TRANSLATION_PROVIDER`). The default is `disabled`, which returns an honest 503.
- Visual search uses perceptual hashing, which finds near-duplicates and similar compositions, not semantic matches. Embeddings are planned.
- Push needs a Firebase project and service account (`PUSH_PROVIDER=fcm`). Email verification and data export aren't built yet.
- Calls need a TURN server (coturn) in production. Group calls use a mesh of up to 8 people; there's no SFU or live streaming yet.
- Messages aren't end-to-end encrypted. Voice-note duration is reported by the client, not probed on the server.
- Feeds (home, reels) are ordered by recency only.

### ⏭ Next
- Phase 5: AURI (AI provider adapter, quotas, confirmation gates), Missions

## Android: `Mobile/`
- Not started. It begins after the backend MVP.
