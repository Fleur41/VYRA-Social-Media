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

## Scaling notes
- The API is stateless (JWT), so it can scale horizontally behind a load balancer.
- Throttle counters live in Redis.
- `CONN_MAX_AGE` keeps database connections open between requests. Add PgBouncer at scale.
- Real-time chat, calls and live streams will use Channels or a managed provider and a WebRTC SFU, not the Django request workers.
