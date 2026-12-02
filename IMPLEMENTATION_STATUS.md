# VYRA: implementation status

_Last updated: 2026-12-02 (Phase 3 backend)_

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

### Known limitations
- Videos aren't transcoded yet (no HLS or renditions); they're served as uploaded.
- Story replies need messaging (Phase 4); stories support emoji reactions for now.
- Translation needs a provider configured (`TRANSLATION_PROVIDER`). The default is `disabled`, which returns an honest 503.
- Visual search uses perceptual hashing, which finds near-duplicates and similar compositions, not semantic matches. Embeddings are planned.
- Push notifications (FCM), email verification and data export aren't built yet.
- Feeds (home, reels) are ordered by recency only.

### ⏭ Next
- Phase 4: messaging (Channels), attachments, voice notes, FCM push, call signaling
- Phase 5: AURI (AI provider adapter, quotas, confirmation gates), Missions

## Android: `Mobile/`
- Not started. It begins after the backend MVP.
