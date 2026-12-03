# VYRA: implementation status

_Last updated: 2026-12-04 (Phase 6 backend)_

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

### ✅ Phase 5: AURI and Missions (backend)
- Provider adapter: `disabled` (default), `anthropic` (Claude via the official SDK: `claude-opus-5-5`, streaming, prompt caching, refusal fallback) and a labelled `fake` for dev and tests
- Conversations with streaming (SSE), stop, retry, clear and delete history, feedback and reporting
- A strict tool allowlist: read tools with the user's visibility rules, and propose tools that only create drafts. The confirmation gate runs real services, and failures are reported honestly
- Caption suggestions and content plans (structured JSON output); "Why am I seeing this?" explanations
- Consent and transparency: an AURI on/off switch, a save-history switch, interests only with personalization, and `auri/context/`
- Quotas (per user per day), a global token budget, a rate limit and a per-reply output cap; logs hold only metadata
- Missions: 5 seeded templates, join, pause, resume and cancel, automatic progress from real activity, manual steps, opt-in reminders, interest-matched suggestions
- Story reactions expanded to 24 emoji
- 199 tests passing on PostgreSQL 17 and on SQLite; verified in Docker (uvicorn SSE, migrations, beat tasks)

### ✅ Phase 6: communities, opportunities, live and moderation (backend)
- Communities: discovery (search, topics), public and private (join requests), roles (owner, admin, moderator, member) with a strict hierarchy, ownership transfer, remove and ban, posts, comments, pins, reversible moderator removals and a per-community mod log
- Opportunities and events: six kinds (no job listings), provenance on every listing, a safety notice, https-only links, IANA time zones, search filters, saves with opt-in reminders, responses only the organizer sees, and a scam-pattern check that holds listings for staff review
- Live: provider adapter (`disabled` by default, `livekit`, labelled `fake` for tests) with short-lived JWTs (viewers can't publish), audiences (public, followers, community), host controls (remove viewers, delete chat, chat on/off), live chat over the socket, auto-end, a not-recorded notice and 30-day chat retention
- Moderation: reports for every new target plus AURI replies (feedback `report` now reaches the queue), content snapshots with 90-day retention, a staff queue with claim and group resolution, enforcement (remove content, warn, suspend, end live), appeals reviewed by a different moderator, and suspension status and appeals without signing in
- Posts and comments can be hidden by moderators (`removed_at`) and restored on appeal
- 238 tests passing on PostgreSQL 17 and on SQLite

### Known limitations
- Videos aren't transcoded yet (no HLS or renditions); they're served as uploaded.
- Story replies as DMs aren't wired yet; stories support emoji reactions for now.
- Translation needs a provider configured (`TRANSLATION_PROVIDER`). The default is `disabled`, which returns an honest 503.
- Visual search uses perceptual hashing, which finds near-duplicates and similar compositions, not semantic matches. Embeddings are planned.
- Push needs a Firebase project and service account (`PUSH_PROVIDER=fcm`). Email verification and data export aren't built yet.
- Calls need a TURN server (coturn) in production. Group calls use a mesh of up to 8 people; there's no SFU or live streaming yet.
- AURI needs `AURI_PROVIDER=anthropic` and `ANTHROPIC_API_KEY`. The real provider is tested against a mocked SDK client; a live call hasn't been run yet. AURI image understanding (alt text from photos) isn't built.
- Live needs a LiveKit server (`LIVE_PROVIDER=livekit`, `LIVEKIT_*`). Token issuing and room calls are tested against a mocked HTTP client; no live stream has run yet. There's no LiveKit webhook sync yet: Django ends lives on host action or timeout. Lives aren't recorded, and followers aren't notified when someone goes live.
- Communities don't send notifications (join approvals, new posts) yet, and community posts are text plus a link (no media).
- The opportunity scam check is a keyword heuristic, not a classifier; user reports remain the main signal.
- Moderation has no automatic content classifiers (images, text toxicity) and no age-appropriate safeguards yet.
- Messages aren't end-to-end encrypted. Voice-note duration is reported by the client, not probed on the server.
- Feeds (home, reels) are ordered by recency only.

### ⏭ Next
- Phase 7: production hardening (load and security tests, monitoring, backups, data export)

## Android: `Mobile/`
- Not started. It begins after the backend MVP.
