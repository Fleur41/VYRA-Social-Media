# VYRA backend: architecture decisions

## Overview
```
 Android app (Kotlin/Compose)
        │  HTTPS, JSON, Bearer JWT
        ▼
 Django REST Framework  ──►  PostgreSQL (primary data)
   /api/v1/*            ──►  Redis (cache, throttles, Celery broker)
        │               ──►  S3-compatible object storage (private media, signed URLs) + CDN
        ▼
 Celery workers + beat (token cleanup, orphan media cleanup; later: push, media processing, AI)
```

## ADR-001: Django JWT is the single source of identity
- **Decision:** Use Django users and SimpleJWT. Firebase Auth is **not** used. Firebase can still be used later for FCM, Analytics and Crashlytics, but not for identity.
- **Why:** A single source of truth. Server-side revocation and account deletion stay simple.
- **Tokens:** Access tokens last 15 minutes and refresh tokens 30 days. Refresh tokens rotate, and the old one is blacklisted on every refresh.
- **Revocation:** Each user has a `session_version`, and every JWT carries it in an `sv` claim. Logout-all, password change, password reset and deletion increment the version, so tokens already issued stop working immediately (`apps/accounts/authentication.py`).

## ADR-002: One app per resource, with a service and selector layer
- `apps/<resource>/` contains `models`, `services` (writes, transactions, side effects), `selectors` (reads and authorization rules), `serializers`, `views`, `urls` and `tests`.
- All post visibility rules live in `apps/posts/selectors.py::visible_posts_for`. Detail and list endpoints both use it, so authorization can't drift between them.
- Profile privacy rules live in `apps/social_graph/selectors.py`.

## ADR-003: Privacy and authorization
- Every endpoint checks authorization on the server. A hidden or unauthorized resource returns a 404, so the response doesn't reveal that it exists.
- A block works in both directions. It removes follows, close-friend links and notifications between the two accounts.
- When a private account becomes public, its pending follow requests are approved automatically.
- When an original post becomes invisible to a viewer, reposts of it become invisible to them too.

## ADR-004: Media
- Uploads happen in two steps: `POST media/` returns an id, then `POST posts/` attaches it. This fits WorkManager retries on Android.
- Images are checked with Pillow and re-encoded, which strips EXIF data such as GPS location. Videos are checked by size, extension and content type. Transcoding and deeper inspection come in Phase 3.
- In production, files go to a private S3 bucket and are served through signed, expiring URLs (`USE_S3=true`).
- A post's `allow_downloads` flag records the creator's download permission. Phase 3 enforces it in the download flow.

## ADR-005: Counters and pagination
- Like, comment and repost counts are stored on the post and updated atomically with `F()` expressions. This keeps feed queries free of extra joins.
- Liking and saving are idempotent, which suits optimistic UI with retries.
- All lists use cursor pagination with a stable order (`-created_at, -id`), which maps directly onto Paging 3.

## ADR-006: Feed ranking
- Phase 2 orders the feed by recency. Muted accounts and hidden posts are excluded.
- A ranking service that balances relevance, recency, diversity and safety, with "Why am I seeing this?", is planned for the recommendations phase.

## ADR-007: Reels are posts
- A reel is a `Post(kind="reel")` with a single processed video. Likes, comments, saves, reports, visibility rules, translation and downloads all work on it with no extra code.
- The `reels` app adds `Audio` for sound attribution. An original sound is extracted with ffmpeg after processing, and its creator controls `allow_reuse` and `allow_download`.

## ADR-008: Video processing runs in the worker
- A video upload is saved with `processing_status=pending`, and Celery runs ffprobe and ffmpeg after the transaction commits. That stores the duration, the dimensions (rotation-aware), `has_audio`, a thumbnail and a visual fingerprint.
- Posts whose media isn't `ready` are visible only to their author. Failed videos keep a `processing_error` the app can display.
- If ffmpeg is missing, the task retries; it never marks a video as ready without checking it.
- Next steps: transcoding to HLS, multiple renditions, and a managed media pipeline (for example MediaConvert or Mux) at scale.

## ADR-009: Stories expire on read, not just on cleanup
- Every story query filters on `expires_at > now`, so an expired story is never served, even if the cleanup task is late. A beat task purges expired rows and files every 15 minutes.

## ADR-010: Translation behind a provider interface
- `TRANSLATION_PROVIDER` selects `disabled`, `libretranslate` or `google`. The `fake` provider is test-only and refused unless `ALLOW_FAKE_PROVIDERS` is set.
- Results are cached in `Translation`, keyed by a sha256 hash of the source text, the target language and the provider. Editing content changes the hash, so stale translations are never served. Originals are never overwritten.
- Translation is user-triggered and limited to content the requester can see.

## ADR-011: Downloads follow creator rules and use short-lived links
- `apps/downloads/permissions.py` is the single source of truth for download rights and for the long-press action sheet.
- Links are pre-signed S3 URLs, or Django-signed tokens that expire after 5 minutes in development. The token view re-checks visibility and creator permission at download time.
- Audio-only export is limited to original sound whose creator opted in. Licensed music is never exportable.

## ADR-012: Visual search MVP with perceptual hashing
- A 64-bit dHash is computed for images and video thumbnails. The `PHashIndex` scans up to `VISUAL_SEARCH_CANDIDATES` fingerprints of recent public media the viewer can see.
- Uploaded query images are analysed in memory and never stored.
- To scale, implement `VisualIndex` with image embeddings in pgvector or a vector database. The API and the privacy filtering don't change.

## Scaling notes
- The API is stateless (JWT), so it can scale horizontally behind a load balancer.
- Throttle counters live in Redis.
- `CONN_MAX_AGE` keeps database connections open between requests. Add PgBouncer at scale.
- Real-time chat, calls and live streams will use Channels or a managed provider and a WebRTC SFU, not the Django request workers.
