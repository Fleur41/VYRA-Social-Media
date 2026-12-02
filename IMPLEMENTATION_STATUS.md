# VYRA: implementation status

_Last updated: 2026-12-02_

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
- 65 tests passing (SQLite locally; CI runs them on PostgreSQL)

### Known limitations
- The test suite hasn't been run against PostgreSQL on a developer machine yet, because Docker wasn't running. CI covers it.
- Video uploads are only checked by type and size. Transcoding, thumbnails and duration come in Phase 3.
- Push notifications (FCM), email verification and data export aren't built yet.
- The feed is ordered by recency only.

### ⏭ Next
- Phase 3: Stories (24-hour expiry), Reels, translation provider abstraction, authorized downloads, visual search MVP
- Phase 4: messaging (Channels), attachments, voice notes, FCM push, call signaling
- Phase 5: AURI (AI provider adapter, quotas, confirmation gates), Missions

## Android: `Mobile/`
- Not started. It begins after the backend MVP.
