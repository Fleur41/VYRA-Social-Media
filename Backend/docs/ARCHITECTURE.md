# VYRA backend: architecture decisions

## Overview
```
 Android app (Kotlin/Compose)
        │  HTTPS + JSON + Bearer JWT          WSS (chat, receipts, typing, call signaling)
        ▼                                      ▼
 Django REST Framework /api/v1/*      Channels consumer (uvicorn)
        │                                      │
        ├──► PostgreSQL (primary data)         └──► Redis channel layer
        ├──► Redis (cache, throttles, quotas, Celery broker)
        ├──► S3-compatible object storage (private media, signed URLs)
        ├──► AI provider (AURI, streamed), translation provider, LiveKit room tokens
        ▼
 Celery workers + beat: push (FCM), email, video thumbnails, data exports, live fan-out,
 reminders, and retention clean-up (stories, views, sessions, chats, snapshots, exports)

 Calls: WebRTC peer-to-peer or via TURN. Live: LiveKit SFU. Neither passes through Django.
```
The full diagram is in the [root README](../../README.md#architecture).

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
- Images are checked with Pillow and re-encoded, which strips EXIF data such as GPS location. Videos are transcoded by the worker to H.264 MP4 without any metadata before anyone else can see them (ADR-041).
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
- Transcoding and renditions were added in ADR-041. Next: HLS behind a CDN, and a managed media pipeline (for example MediaConvert or Mux) at scale.

## ADR-009: Stories expire on read, not just on cleanup
- Every story query filters on `expires_at > now`, so an expired story is never served, even if the cleanup task is late. A beat task purges expired rows and files every 15 minutes.

## ADR-010: Translation behind a provider interface
- `TRANSLATION_PROVIDER` selects `disabled`, `libretranslate` or `google`. The `fake` provider is test-only and refused unless `ALLOW_FAKE_PROVIDERS` is set.
- Results are cached in `Translation`, keyed by a sha256 hash of the source text, the target language and the provider. Editing content changes the hash, so stale translations are never served. Originals are never overwritten.
- Translation is user-triggered and limited to content the requester can see.
- Checked against a real LibreTranslate 1.10 server on 2026-12-07 (posts, comments and messages; all eight languages to and from English). French, Spanish and Portuguese read well. Swahili and Hindi don't: short Swahili comments are often detected as Spanish or English with high confidence ("Asante sana!" became "Healthy ass!"), and greetings come out wrong even with the source language set. Arabic to English dropped a sentence. Detection confidence doesn't separate right from wrong, so a threshold wouldn't fix it. LibreTranslate is fine for development; compare another provider on Swahili, Hindi and Arabic before launch.

## ADR-011: Downloads follow creator rules and use short-lived links
- `apps/downloads/permissions.py` is the single source of truth for download rights and for the long-press action sheet.
- Links are pre-signed S3 URLs, or Django-signed tokens that expire after 5 minutes in development. The token view re-checks visibility and creator permission at download time.
- Audio-only export is limited to original sound whose creator opted in. Licensed music is never exportable.

## ADR-012: Visual search MVP with perceptual hashing
- A 64-bit dHash is computed for images and video thumbnails. The `PHashIndex` scans up to `VISUAL_SEARCH_CANDIDATES` fingerprints of recent public media the viewer can see.
- Uploaded query images are analysed in memory and never stored.
- To scale, implement `VisualIndex` with image embeddings in pgvector or a vector database. The API and the privacy filtering don't change.

## ADR-013: One WebSocket gateway, events pushed after commit
- Django Channels on uvicorn (ASGI) at `/ws/`, with the access JWT in the `Authorization` header (or `?token=` for browsers, which can't set headers). The same `VyraJWTAuthentication` rules apply, so revoked sessions and wrong session versions are rejected (close code 4401). The socket closes when the token expires (4403); the app reconnects with a fresh token.
- Each user joins the group `user.<id>`. Apps push events through `realtime.events.send_to_users`, which sends only after the DB transaction commits. That way a client never receives an event for data that rolled back.
- Client-to-server actions (`ping`, `typing`, `call.signal`) are registered by the owning app with `@register_action`. The gateway knows nothing about messaging or calls.
- Channel layer: Redis in dev and prod, in-memory in tests. Redis must wait longer than channels does for an event (`socket_timeout` in `CHANNEL_LAYERS`), or quiet sockets are cut. Events carry plain JSON values only; the tests check that they fit Redis.
- REST stays the source of truth: every write goes over HTTP, and the socket only notifies. A client that missed events just refetches.

## ADR-014: Messaging model
- `Conversation` (direct or group) with a `Membership` per user that holds role, status (active, request or left), mute, `last_read_at` and `cleared_at`. A direct chat is unique per pair through a sorted `direct_key`.
- **Message requests:** a direct message from someone the recipient doesn't follow lands in their requests box. The sender can send at most 3 messages until it's accepted. Declining is silent. Users can turn requests off.
- **Blocks:** blocked users can't open or send in a direct chat, and can't be added to a group together.
- **Idempotent sends:** an optional `client_id` is unique per sender, so a retried send returns the original message (200) instead of creating a duplicate.
- **Unsend** works within 15 minutes for everyone. It removes the body, attachment, reactions and cached translations. "Delete for me" (`MessageHide`) and "clear chat" (`cleared_at`) only affect the viewer.
- **Read receipts are mutual:** if either side turns them off, neither sees the other's `last_read_at`.
- **Attachments** are uploaded first, then referenced. They're served only to members, through an authenticated endpoint (or a pre-signed S3 redirect), never at a public URL. Image EXIF data is stripped.
- **Shared posts** are re-checked per viewer: a member who can't see the post gets `shared_post: null`.

## ADR-015: Push notifications behind a provider interface
- `PUSH_PROVIDER` can be `disabled` (the default; it logs and sends nothing), `fcm` (FCM HTTP v1, OAuth2 service account via google-auth), or `fake` (tests only, guarded by `ALLOW_FAKE_PROVIDERS`).
- Checked against a real Firebase project on 2026-12-07: FCM accepted the credentials and the message formats (`validate_only`), and dead tokens were removed. Follow, message and call pushes were then delivered to a real browser (Chrome), without the message text, and on 2026-12-10 to the Android app on an emulator (ADR-048). That run found that a rejected message (too large, or a reserved data key) also counted as a dead token and deleted every recipient's device; now only errors about the token itself do.
- **Payloads never carry private content.** Message pushes say "New message from @x" plus ids for deep links, and the app fetches the content over the API.
- Pushes are sent from Celery after commit. Unregistered tokens are pruned automatically, and all devices are removed when the user logs out everywhere or changes their password.
- No push goes out for muted chats or when `notify_messages` is off.

## ADR-016: Calls are WebRTC; Django handles state and signaling only
- Audio and video never pass through Django. Peers connect with WebRTC using STUN, and TURN for restrictive networks.
- Django stores `CallSession` and `CallParticipant` (ringing → active → ended, missed or declined) and relays SDP offers, answers and ICE candidates over the socket (`call.signal`). Before relaying, it checks that the sender has joined and the recipient is in the same live call. Nothing is stored.
- A conversation can have only one live call (a DB constraint). Unanswered calls become `missed` after `CALL_RING_SECONDS` (a beat task every 15 seconds).
- Calls are only possible in accepted chats: no cold calls from message requests.
- TURN credentials follow the coturn REST scheme (HMAC of `expiry:user_id`) and are short-lived. Without TURN, `turn_configured: false` tells the app that calls may fail on some networks. We don't pretend otherwise.
- Checked with a real coturn 4.19 server on 2026-12-07: two callers on networks that can't reach each other, credentials from `calls/ice-servers/` and signaling over the VYRA socket. Audio and video went both ways over UDP and TCP, and the same call without TURN failed. Expired and forged credentials were refused, and an allocation could still be refreshed after its credentials expired, so long calls aren't cut off at `TURN_CREDENTIAL_TTL_SECONDS`.
- Every signed-in user gets TURN credentials, and coturn's defaults relay to private addresses (the test reached the database's address). Production uses `deploy/coturn/turnserver.conf.example`, which blocks private, loopback and metadata ranges and TCP relaying, on a server of its own.
- Group calls use a mesh of up to `CALL_MAX_PARTICIPANTS` (8). Live streams use an SFU through the live provider (ADR-023); moving large group calls onto it is future work.

## ADR-017: AURI behind a provider adapter; Claude by default when configured
- `AURI_PROVIDER` can be `disabled` (the default; it returns an honest 503 and stores nothing), `anthropic`, or `fake` (dev and tests only, guarded by `ALLOW_FAKE_PROVIDERS`; replies are labelled "[demo AURI]").
- The `anthropic` provider uses the official SDK (`anthropic` 2.x, `AsyncAnthropic`), model `claude-opus-5-5`, adaptive thinking (the model default), `output_config.effort` (`AURI_EFFORT`, default `medium`), and streaming. It also uses server-side refusal fallback (`fallbacks: "default"`; turn off with `AURI_REFUSAL_FALLBACK=false`) and prompt caching: the static system prompt is cached, and per-user context sits in a second block after it.
- The SDK retries 408, 429, 5xx and connection errors twice. Timeouts, rate limits and server errors become `AIFailed`: the reply is saved as `failed` with a retry option. Bad credentials become `AIUnavailable`. A refusal is saved as `refused` with a safe message.
- The API key lives only on the server. The Android app talks only to VYRA.

## ADR-018: AURI can draft, never act; confirmation is the gate
- Tools are a strict allowlist with JSON-schema validation (`strict: true`). Every input is validated again on the server, because inputs stream eagerly. Unknown tools and invalid input return an `is_error` tool result, never an exception.
- **Read tools** (`search_public_posts`, `list_missions`, `get_my_profile`) run with the user's own visibility rules: blocked, private and hidden content stays hidden.
- **Propose tools** (`propose_post`, `propose_message`, `propose_follow`, `propose_mission`) only create an `AuriAction` in `proposed` state, which expires after 1 hour. The tool result tells the model that nothing has happened yet.
- `POST /auri/actions/{id}/confirm/` runs the normal service with the user's permissions (block rules, message requests, privacy). A failure is saved as `failed` and the real API error is returned. Nothing is reported as done unless the backend did it.
- **Prompt injection:** other users' text (captions, bios) is wrapped in `<untrusted_content>`, and the system prompt tells the model to treat it as data. Even an injection that slips through can only produce a draft the user sees and must confirm.
- Tool loops are capped (`AURI_MAX_TOOL_ROUNDS`). Tools are never run from a response cut off by `max_tokens`.

## ADR-019: AURI cost controls and streaming
- Limits: per-user daily requests and tokens (`AURI_DAILY_REQUESTS`, `AURI_DAILY_TOKENS`), a global daily token budget (`AURI_GLOBAL_DAILY_TOKENS`), the DRF throttle `auri` (20/min), and `AURI_MAX_OUTPUT_TOKENS` per reply. Cache reads and writes count toward the token quota.
- Every check runs before anything is stored, so a refused request (503, 429 or 403) leaves no trace.
- Streaming uses server-sent events from an async generator on uvicorn: `start` (reserved), `delta`, `action`, `done`, `error`. Closing the connection is the Stop button: the orchestrator is cancelled and the partial reply is kept as `stopped`. Clients must also accept `application/json` (the Android app sends `Accept: text/event-stream, application/json`): refusals before the stream starts are JSON, and a request that accepts only `text/event-stream` gets 406.
- AURI views skip the per-request DB transaction (`non_atomic_requests`), so no transaction stays open during a model call.
- Logs record ids, statuses and token counts only, never prompt or reply text. The admin shows message metadata and feedback, not content.

## ADR-020: Missions progress only from real activity
- Templates with ordered steps are seeded by a migration and editable in the admin. Step kinds: `manual`, `create_post`, `create_reel`, `create_story`, `follow_accounts`, `start_conversation`.
- Automatic steps advance from `post_save` signals after commit, and only for active enrollments and activity after joining. They can't be self-reported (400). Manual steps are ticked by the user.
- Suggestions match the user's selected interests, and only when personalization is on. The response says why (`matched_interests`) and whether it was personalized.
- Reminders are opt-in, sent at most once a day at the chosen UTC hour (an hourly beat task), and contain only template text.

## ADR-021: Communities moderate themselves, with an audit trail
- `Membership` holds role (`owner`, `admin`, `moderator`, `member`) and status (`active`, `pending`, `banned`). A DB constraint allows one owner per community.
- Everyone acts only on people below their own role, and can only grant roles below their own. Ownership moves only through an explicit transfer.
- Moderator removals hide posts and comments (`removed_at`) instead of deleting them, so they can be restored. Authors delete their own content for real.
- Every moderator action is written to `ModLogEntry`, which the community's moderators can read.
- Private communities can be found by name, but posts, members and community lives are for active members only.
- Platform moderation sits above this: VYRA staff can suspend a whole community (ADR-024).

## ADR-022: Opportunities show provenance and are screened for scams
- There's no job kind. Listings are collaborations, projects, learning events, meetups, creator partnerships and volunteering, and VYRA never claims to verify them.
- Every listing shows who's behind it (account age, verification, community, link domain) next to a fixed safety notice. External links must use https.
- A conservative regex check (`opportunities/safety.py`) looks for fees to apply, untraceable payments, requests for credentials and guaranteed income. A match holds the listing as `under_review` and files an automatic report through a signal in the same transaction. Staff then publish it (dismiss) or remove it. Editing out the trigger words doesn't release a held listing.
- Responses are a short note only the organizer sees. Reminders are opt-in, one per saved listing, and contain only the title.

## ADR-023: Live streaming through an SFU provider
- `LIVE_PROVIDER` can be `disabled` (the default: an honest 503 and no state change), `livekit`, or `fake` (dev and tests only).
- LiveKit access tokens are HS256 JWTs signed with the API secret. Hosts get `canPublish`; viewers subscribe only. `canPublishData` is off because chat goes through the VYRA API, where it's rate limited, stored and moderated. Tokens are short-lived (`LIVE_TOKEN_TTL_SECONDS`) and only needed to connect.
- Room admin calls (`DeleteRoom` when a live ends, `RemoveParticipant` when a host removes a viewer) go through LiveKit's Twirp API after commit. Failures are logged. `DeleteRoom` needs the `roomCreate` grant; `RemoveParticipant` needs `roomAdmin`.
- A token that was already handed out still opens a connection after its holder is removed or the live ends (the open-source LiveKit server doesn't revoke tokens). So LiveKit calls `live/webhooks/livekit/` whenever someone connects, and VYRA checks them again: people who may no longer watch are disconnected, and a room whose live has ended is closed. The webhook is signed with the API secret over a hash of the body. Without it, an old token keeps working until it expires, so it's required in production. Use a separate LiveKit project or server per environment: rooms VYRA doesn't know are closed.
- Checked against a real LiveKit 1.13 server on 2026-12-07 with real audio and video: publish, watch, viewers can't publish, remove, end, and reusing old tokens. That run found the `DeleteRoom` grant was wrong (401), so ending a live hadn't disconnected anyone.
- The audience rules match posts (a private host's `public` live is for followers), plus `community` lives for active members. Blocked users and removed viewers get a 404.
- One live per host (a DB constraint). Lives end after `LIVE_MAX_HOURS`; scheduled lives that never start end a day later (a beat task every 5 minutes).
- Lives aren't recorded, and the API says so on every session. Chat is deleted `LIVE_CHAT_RETENTION_DAYS` (30) after a live ends. Recording through LiveKit Egress would need consent copy and storage rules first.
- Live events go to the host and current viewers through the per-user socket groups. That is fine for small and medium audiences. Very large lives should move chat to a dedicated broadcast group or LiveKit data channels.

## ADR-024: Platform moderation queue, enforcement and appeals
- Reports cover posts, comments, accounts, communities and their posts and comments, lives and live chat, opportunities, and AURI replies. AURI feedback `report` files one automatically.
- Each report stores `target_type`, `target_id` and a `content_snapshot` of the text when it was reported, so the evidence survives edits and deletion. Snapshots are cleared `MODERATION_SNAPSHOT_RETENTION_DAYS` (90) after resolution. For AURI, only the reply is captured, never the user's prompt.
- The staff queue (`is_staff` or `moderation.review_report`) never shows who reported something. A decision resolves every open report on the same target.
- Enforcement is a `ModerationAction`: `remove_content` (reversible hiding through `removed_at` on posts and comments, removal for listings, suspension for communities), `warn`, `suspend`, `end_live`. The affected person sees the decision, the moderator's note and the removed text in `me/moderation/`, but never internal notes or reporters.
- Suspension sets `is_active = false`, which every content query already honours, so the account's content disappears. It also revokes every session and ends any live. Suspensions can be temporary (a beat task lifts them) or last until lifted. Staff accounts can't be suspended from the queue.
- Appeals: one per decision, within `MODERATION_APPEAL_DAYS`. A different moderator must decide; overturning restores the content or lifts the suspension. Suspended people can't sign in, so the public `moderation/suspension/` endpoints accept their password to show the decision and take an appeal, and login answers `account_suspended` only when the password is right. That answer carries a signed token, valid for 30 minutes and only for these two endpoints, so people who sign in with Google (and have no password) can appeal too and the app never keeps a password.
- Pushes about decisions carry no content ("There's an update about your account").

## ADR-025: Account deletion repairs what it leaves behind
- `delete_account` sends `account_deleting` before the user row goes. Each app's `deletion.py` notes which shared rows are affected (posts liked, audio reused, communities owned) and returns a cleanup that runs after the cascade, in the same transaction.
- Cleanups recount denormalised counters from the source tables rather than decrementing, so they're correct even if a counter had drifted.
- A community whose owner leaves goes to the most senior active member (admin, then moderator, then member; oldest first), with a mod-log entry. A community with no one left is deleted.

## ADR-026: Age rules from a self-declared date of birth
- Sign-up requires `birth_date`. Under `MIN_SIGNUP_AGE` (13) is refused before anything is stored. The date is used only by `apps/accounts/age.py` and is never returned or shown; clients get `age_group`.
- Teens (under `ADULT_AGE`) start private and only get messages from people they follow (no message requests). Live needs `LIVE_MIN_AGE` (16); AURI needs `AURI_MIN_AGE` (18). All four are settings so they can follow local law.
- Accounts created before age collection are `unknown` and treated as adults, because blocking existing users needs a product and legal decision. They can add a birth date once; corrections go through support so the rules can't be stepped around.
- Age is self-declared. Verification or estimation would need a provider and its own privacy review.

## ADR-027: Data export as a background ZIP with a signed link
- `POST me/export/` needs the password, then a Celery task writes a ZIP of JSON files plus the person's media. The archive is stored privately and served through a pre-signed S3 URL or a Django-signed token (separate salt from downloads), both short-lived.
- What's in it is decided per area in `collectors.py`: everything the person made or that describes their account. Conversations include member names and only the person's own messages. Moderation decisions match what the app shows (no internal notes or reporters). Device push tokens are credentials and are left out.
- One export at a time, at most one a day; archives are deleted after `DATA_EXPORT_TTL_DAYS` (7) by a beat task, and immediately when the row goes (including account deletion). Admin shows status only, never the archive.

## ADR-028: Observability without personal data
- Sentry is optional (`SENTRY_DSN`). The 3.x `data_collection` option turns off user info, cookies, query strings, request bodies, database query data, stack-frame variables and AI inputs/outputs; `before_send`/`before_send_span` strip anything left and hide signed tokens in URLs. Tracing is off unless `SENTRY_TRACES_SAMPLE_RATE` is set.
- Prometheus metrics count requests and latency by method, route **name** and status. Raw paths would carry usernames, ids and tokens. `/metrics` needs a bearer token and 404s otherwise. With several uvicorn workers, set `PROMETHEUS_MULTIPROC_DIR`.
- Readiness checks Postgres and Redis, since throttles, quotas, the channel layer and Celery all need Redis.

## ADR-029: Production guardrails are tested, not remembered
- `common/checks.py` adds deploy checks (fake providers, short metrics token, `.local` sender, JWT key equal to `SECRET_KEY`, local media storage, per-process cache or channel layer). A test runs `check --deploy --fail-level WARNING` against `config.settings.prod` in a clean environment.
- `prod.py` pins `DEBUG = False` whatever the environment says. HSTS preload is opt-in because it's hard to undo.
- An allowlist test walks every route: anything not deliberately public must answer 401 to anonymous GET, POST, PATCH and DELETE. The OpenAPI schema and Swagger UI are staff-only in production.
- CI runs `pip-audit` and `bandit`. List endpoints have an N+1 test: query counts must not grow with page size.

## ADR-030: Backups are pg_dump plus a restore drill
- `scripts/backup_db.sh` writes a custom-format dump, checks it is readable, writes a SHA-256 file and can copy both to an encrypted bucket. `restore_db.sh` verifies the checksum and restores in one transaction, and refuses unless `RESTORE_CONFIRM` names the target.
- `restore_drill.sh` restores into a scratch database and compares every table's row count. A managed database's point-in-time recovery is the primary protection; these dumps are the portable, tested second copy.
- Media lives in S3 with versioning (and replication if needed); it isn't in the database dumps.

## ADR-031: Account deletion on the web
- Google Play needs a web link where people can delete their account. `/account/delete/` is a server-rendered Django page (no JavaScript) outside the JSON API.
- It uses the same rule as the app: the right login and password plus an explicit confirmation delete immediately through `delete_account`. Email confirmation would add friction without adding protection, since the password alone already allows deletion through the API. Suspended accounts can delete themselves; their moderation records stay, unlinked.
- Wrong and unknown logins get the same answer with similar timing. Attempts are limited per IP and per login (hashed, so no emails are stored in Redis). The password is marked sensitive so it never reaches error reports.
- Strict per-page CSP (no scripts; styles by nonce; no framing), `no-store` caching and CSRF. The global CSP stays empty so the API and admin are unaffected.
- The page states what's kept and for how long, using `BACKUP_RETENTION_DAYS`, `LOG_RETENTION_DAYS` and the snapshot retention, so those settings must match the real infrastructure.

## ADR-032: Search and Explore in PostgreSQL, ranked in Python
- Search runs in PostgreSQL with pg_trgm word similarity and GIN trigram indexes on captions, usernames, display names, hashtags and community names (`search/0002`). It tolerates typos and works across languages without stemming. A dedicated engine (OpenSearch, Meilisearch) is only worth it at a much larger scale; the selectors are the only place that would change. SQLite (tests) falls back to substring matching.
- Every query starts from the existing visibility selectors. Hashtag counts and trending only count public posts, so a tag used only on private posts can't be discovered.
- Explore ranking is explainable rather than engagement-maximising: `(1 + likes + 2×comments + 3×reposts) / (age_hours + 2)^gravity`, ×1.6 for chosen interests (only with personalization on), ×0.5 for accounts already followed, then a diversity pass (one creator at most once in any 4 items). Each item carries a human-readable reason.
- Candidates are the most recent and most liked posts in the window (`EXPLORE_CANDIDATES`), scored in Python. The ranked id list is cached per person for 5 minutes so pages don't shift. Every page re-checks visibility, so a mute, hide or block applies immediately.
- Trending hashtags rank by the number of different accounts using them in the window, so one account can't make a tag trend; the list is the same for everyone and cached.
- Topic tabs (Music, Gaming, ...) are staff-curated sets of hashtags (`Topic`, editable in the admin, seeded by a migration). Regional trending isn't built: the prompt allows it only with an opt-in.
- Recent searches aren't stored on the server; the app keeps them on the device.

## ADR-033: Mentions and tags are consented, not just parsed
- The person mentioned or tagged decides: `allow_mentions_from` and `allow_tags_from` (everyone, people they follow, no one) and optional tag review. Blocks always win, and they must be able to see the post, so a mention never exposes a followers-only or close-friends post.
- A `Mention` row exists only for a mention that was allowed. Clients link only the usernames returned in `mentions`; any other @text stays plain text. Captions and comments are re-synced on edit: only new mentions notify, and removed ones withdraw their notification. A narrower audience prunes mentions.
- `PostTag` keeps `removed` rows so someone who untagged themselves can't be re-tagged on that post. Every refusal returns one identical message, so tagging can't reveal whether someone blocked you or what their settings are.
- Mentions and tags are prefetched with posts (`POST_PREFETCH`); the blocked-id set is looked up once per response. The N+1 test covers feeds, comments and the Tagged tab with mentions and tags present.
- Not built yet: mentions in stories and messages, and hiding individual tagged posts from your profile.

## ADR-034: Ranked Home and Reels with a Latest option and a reset
- Home ranks the same set as before (you + people you follow, newest 500): `log-engagement / (age_hours + 2)^1.1 × affinity × interest`, with your own post from the last 2 hours on top and no account twice within 3 posts when there's an alternative. Recency dominates, so engagement can't bury fresh posts. `?order=latest` and the `home_feed_order` setting keep the newest-first feed.
- Reels: popularity with decay over 30 days, ×1.5 for people you follow, interests ×1.6, creators spaced out; your own reels aren't recommended back to you.
- Affinity comes only from your own explicit actions (likes ×1, saves ×2, comments ×2 over 30 days, log-scaled, up to about 2.5×). "Not interested" on an account's post halves it. It's used only with personalization on and only since `recommendations_reset_at`.
- Shared primitives (candidates, scores, diversity, versioned per-person cache) live in `apps/recommendations/ranking.py`; Explore uses them too. A reset or any settings change bumps the person's cache version, so changes apply on the next request.
- "Why am I seeing this?" (`posts/{id}/why/`) is generated from the same signals, so the explanation can't drift from the ranking.
- Posts seen in the last 7 days rank lower (Home ×0.4, Reels ×0.15, Explore ×0.3): see ADR-036.

## ADR-035: Highlights keep stories by reference; the archive is opt-in
- Stories were promised to be purged within 15 minutes of expiry. Highlights keep that promise for everything else: the purge skips only stories referenced by a `HighlightItem`, or all of an author's stories when they turn on `archive_stories` (off by default).
- Removing a story from its last highlight, or deleting the highlight, deletes an expired story at once, so nothing lingers.
- Highlight stories are served only through highlight endpoints, never through `stories/{id}/`, which keeps its "expired is never served" rule. Profile privacy (private accounts, blocks) applies, and close-friends stories in a highlight follow the owner's current close-friends list.
- "Liked by" is computed once per page: the first post's serializer looks up likes from accounts the viewer follows for every post in the list and caches them in the serializer context (constant queries, tested).

## ADR-036: Views are distinct accounts, reported in batches, kept 90 days
- The app reports on-screen posts in batches (`POST views/`, up to 50) instead of one call per post, so scrolling doesn't flood the API. A view counts when the post was at least half visible for a second (a reel after a second of play), once per person; the author and people who can't see the post never count. A rare parallel batch can over-count by one (`bulk_create(ignore_conflicts)`), which we accept to keep the write path cheap.
- `PostView` rows (who saw what) exist to sink already-seen posts in feeds and to break down the author's insights by source. They are deleted after `VIEW_RETENTION_DAYS` (90) by a daily task; `Post.view_count` keeps the total. Viewer identities are never exposed (unlike story viewers, which are an expected story feature).
- Shares count once per person, post and channel (VYRA chat, share sheet, copied link). Chat shares are recorded by the messaging service when a post is sent; the others are reported by the app. The author's own shares don't count.
- Reel view counts are public, as with plays elsewhere; post view and share counts are the author's insight. Seen-post demotion works with personalization off, because it only reorders what you've already seen and infers nothing about your interests.

## ADR-037: Restrict is silent; time management is measured and enforced on the device
- Restrict sits between mute and block. A restricted person's new comments on your posts are stored with `restricted=True`: visible only to them and you, not counted, no notifications or mentions, until you approve one. Their messages land in your requests (restricting also moves your existing direct chat there), your read receipts are hidden from them, and they can't mention or tag you. Nothing tells them: the comment API shows `needs_approval` only to the post's author, and restricting creates no notification.
- Unrestricting doesn't move a chat back out of requests (you accept it as usual) and doesn't approve earlier comments.
- "Your activity" lists only the requester's own likes, comments, views and Not interested choices, re-filtered through post visibility, with bulk removal through the same services as single actions so counters and notifications stay correct.
- Time spent is measured by the app (foreground time) and reported as a running daily total; the server keeps the maximum per day for 90 days. Daily limits and break reminders are settings that the app enforces on the device, so they work offline and need no server timers.

## ADR-038: Trust basics: per-device sessions, signed email links, versioned legal acceptance
- Each sign-in creates a `LoginSession`; its id rides in every token as `sid` and survives refresh rotation. Signing one device out marks the session revoked (refresh is refused at once) and sets a Redis flag for one access-token lifetime, so that device's access token is rejected too. Logout-all, password change/reset and suspension still bump `session_version`, which covers everything at once. Push devices point at their session, so signing a phone out also stops its notifications.
- Email verification uses a signed token (no table) that binds the account id and the address, expires after `EMAIL_VERIFY_DAYS`, and stops working if the address changes. Nothing is gated on it yet; it proves ownership of the address password resets go to. The web page confirms only on a POST, so link scanners can't verify an address.
- Legal documents are versioned rows; acceptance is a row per person and version, kept for the account's lifetime as proof. Sign-up requires `accept_terms` and records every current version that needs acceptance. A new version with `requires_acceptance` makes `me/legal/` report `acceptance_required` until accepted; the app shows the accept screen. The server doesn't block other API calls meanwhile, so an outdated app can't lock people out.
- Message reports carry only the reported message, never the conversation, and only a member of that chat can report a message someone else sent. Removal reuses the unsend path (text, attachment and reactions cleared for everyone); the report snapshot is the evidence for appeals, so a removed message isn't restored in place.
- Problem reports are support tickets, separate from moderation. The notification email names only the report id; details stay in the admin. Screenshots are re-encoded without metadata. Closed tickets are deleted after `SUPPORT_RETENTION_DAYS`.

## ADR-039: Notifications cover every social event; mission points are a once-per-mission ledger
- Notifications point at what they're about through nullable foreign keys (story, community, community post, live, opportunity, mission enrollment) with CASCADE, so deleting the thing deletes its notifications. `actor` is null for VYRA's own messages (join approved, mission completed), which keeps the approving moderator out of sight (the mod log still records them).
- Every new verb has a setting (`notify_communities`, `notify_live`, `notify_opportunities`, `notify_missions`; story reactions follow `notify_likes`). Push text carries usernames, community names and staff-written mission titles only: never post, comment, chat or listing text.
- "Is live now" is a fan-out, so it runs in Celery after commit, in batches of 1000 rows and 500-person pushes. It goes to accepted followers (or active members for a community live) who could watch, minus anyone who muted or is blocked either way, and is idempotent on retry. The notifications are deleted when the live ends, so nobody taps through to an ended screen.
- A join request notifies every moderator and up; once one of them decides (or the person cancels), the request notifications are withdrawn for all of them. Declining sends nothing.
- Mission points are rows in `PointsEntry`, unique per person and mission, credited inside the completing transaction. Manual steps are self-reported, so "once per mission, ever" is what stops leave-and-rejoin farming. A balance is the sum of the ledger; nothing spends points yet.

## ADR-040: Story replies are messages; hiding is a graph edge; reported stories are kept as evidence
- A story reply is an ordinary direct message with `kind=story_reply` and a nullable link to the story, sent through `messaging.send_message`, so requests, teen rules, blocks, restrict, retries and pushes all apply unchanged. The story preview in a chat is re-checked against story visibility for each reader, so it disappears when the story expires, is deleted or is hidden from them; the message text stays.
- "Hide story from" is a `social_graph.StoryHide` edge, applied in `visible_stories_for` (so story pages, tray, replies and reactions all respect it) and in highlight visibility. It overrides follower and close-friend access, and the hidden person isn't told.
- Stories become a report target. Reporting needs a story you can see now, and a story with an open or in-review report is skipped by the 24-hour purge so the moderator sees the real media. Removal sets `removed_at` (excluded everywhere, including highlights); an overturned appeal clears it if the story hasn't been purged since.

## ADR-041: Every uploaded video is transcoded, without metadata, before others see it
- Post, reel, story and message videos go through one ffmpeg function (`posts/video.transcode`): H.264 + AAC MP4 with faststart, rotation applied to the pixels, and `-map_metadata -1 -map_chapters -1` so nothing the phone recorded (location, device, titles) survives. The processed file replaces the upload, and the original is deleted from storage.
- The main file's shorter side is capped at the first `VIDEO_RENDITIONS` value (1080). Post and reel videos also get smaller versions (720p, 480p) when the source is bigger; stories and message videos get only the main file, since they're short-lived or private.
- Until processing finishes, posts and stories are shown only to their author, and a message video can be sent but only the uploader can open it (others get 409, then a `message.updated` event). Failed videos are never shown to others.
- Progressive MP4 rather than HLS: with a private bucket, HLS needs every segment signed or a signed-cookie CDN. MP4 with faststart streams fine in ExoPlayer, and the app picks a rendition by connection. HLS comes with the CDN.
- Cost: `VIDEO_PRESET` (veryfast) and `VIDEO_CRF` (23) trade CPU against file size; transcoding runs only in Celery workers, which can be scaled separately.

## ADR-042: Two-factor authentication, required for staff
- Authenticator-app codes (TOTP, RFC 6238: SHA-1, 6 digits, 30 s), implemented with the standard library (`twofactor/totp.py`), so any authenticator app works and there's no SMS cost or SIM-swap risk. Secrets are Fernet-encrypted at rest with `TWO_FACTOR_ENCRYPTION_KEY`; codes are single-use (the last accepted time step is stored), 5 wrong codes lock the code step for 15 minutes, and 10 letter-only recovery codes are stored as keyed hashes.
- Sign-in is two steps: a correct password returns a signed 5-minute challenge (bound to the session version), and `auth/2fa/verify/` exchanges it plus a code for tokens carrying an `mfa` claim, kept across refreshes and password changes.
- Optional for everyone; required for staff, superusers and moderators (`STAFF_REQUIRE_2FA`, on by default; production refuses to start without it, `vyra.E006`). Moderation endpoints and the production API schema need the `mfa` claim (403 `two_factor_required` otherwise). The admin sends signed-in staff to `/admin/2fa/` (setup the first time, a code afterwards) until the session has passed it.
- The admin can also be limited to networks (`ADMIN_ALLOWED_NETWORKS`; others get 404) and moved (`ADMIN_URL`). Client IPs now trust `X-Forwarded-For` only for `TRUSTED_PROXY_COUNT` proxies (also DRF's `NUM_PROXIES`). Before, the header was taken as sent, so anyone could forge an IP to dodge per-IP throttles.
- Lost phone and recovery codes: a superuser resets 2FA in the admin, and the person sets it up again.

## ADR-043: Sign in with Google and Apple; VYRA stays the only account system
- The app gets an ID token from the platform SDK (Credential Manager for Google, Sign in with Apple) and posts it to `auth/social/{provider}/`. The server checks the signature against the provider's published keys, the issuer, the audience (`GOOGLE_OAUTH_CLIENT_IDS` / `APPLE_CLIENT_IDS`), expiry and, when sent, the nonce (Apple hashes it). Then VYRA issues its own JWTs, so sessions, the device list, sign-out everywhere, suspensions and two-factor work exactly as with a password.
- A `SocialIdentity` is keyed on the provider's stable `sub`, never the email: emails change and can be recycled. One identity per provider per account.
- A new identity whose email already belongs to a VYRA account is **not** linked automatically (409 `account_exists`): the person signs in with their password and links it from Settings. Auto-linking by email would let anyone who controls a provider account with that address take over the VYRA account.
- A new identity with a new email still goes through sign-up: username, date of birth and accepted Terms (400 `signup_required` with a suggested username). The account has no password until the person sets one (`password/change/` without `current_password`, only while none is set), and the last sign-in method can't be unlinked.
- Each provider is off until its client ids are set (`auth/social/providers/` tells the app which buttons to show; otherwise an honest 503). Data export lists linked providers and emails, not the provider's account id.
- Checked with a real Google ID token from a web page on 2026-12-07: sign-up, sign-in, linking, and refusing a wrong or missing nonce, an altered token, a token for another app and an email that already has an account. Credential Manager on Android and Sign in with Apple are untested.

## ADR-044: More AURI drafts, and alt text from your own photos
- Three new draft kinds: join a community, respond to an opportunity, share a post in a direct message. Like the others they only create an `AuriAction`; confirming runs the normal service (`communities.join`, `opportunities.respond`, `messaging.send_message`), so privacy, blocks, teen rules, message requests and anti-spam apply unchanged. Joining a private community becomes a request. Mission, community and opportunity drafts also store the name (`title` or `name`) next to the id, so the app can say what is being confirmed; doing the draft only uses the id.
- Two new read tools, `search_communities` and `search_opportunities`, use the same visibility selectors as the app (max 5 results, member-written text wrapped as untrusted). The system prompt adds that listings come from members, not VYRA, so AURI never promises a role or payment.
- `auri/tools/alt-text/` sends one image to the provider, and only when the person asks: their own upload (or a video's thumbnail), re-encoded as a downscaled JPEG without metadata, in memory. Nothing is saved: the app shows the suggestion and the person edits it before adding it to the post. It counts against AURI quotas like any request, and the prompt forbids guessing identity or sensitive traits.

## ADR-045: Automatic anti-spam checks on everything people write
- `antispam.screen(user, text, surface)` runs before posts, comments, messages, community posts and comments, live chat and opportunity listings are saved. Rules: a staff-managed blocked-term list, too many links or mentions, links from accounts younger than `ANTISPAM_NEW_ACCOUNT_HOURS`, and the same text (12+ characters) more than `ANTISPAM_REPEAT_LIMIT` times in 10 minutes. Every limit is a setting, staff are exempt, and `ANTISPAM_ENABLED=false` turns it off.
- Only the text being written is read, plus short-lived counters in the cache (the repeat check stores a hash, not the text). No outside service, no reading of other messages, no machine learning.
- A stopped write gets 400 `looks_like_spam` with a plain reason. A `SpamSignal` row records who, where and which rule, never the text, and is deleted after 90 days. The request's transaction rolls back, so the middleware writes the signal after the view returns. Five stops in 24 hours files one automatic `spam` report on the account for moderators.
- Rules over a classifier: they're predictable, explainable to the person, and cost nothing to run. A toxicity or spam classifier can be added behind the same function when moderation load justifies it.

## ADR-046: Product decisions: no crossposting, no AURI premium tier, deleted senders' messages keep their text
Decided by the product owner on 2026-12-06.
- **No crossposting at launch.** Settings won't have a crossposting section, and the app ships without it. Each outside platform needs its own developer account, app review, tokens to store and upkeep. People share posts through the phone's share sheet (`POST_SHARE_URL`, share counts in ADR-036). Revisit if users ask for it.
- **The AURI crown is AURI's brand mark, not a premium tier.** AURI is free for adults within the daily limits (`AURI_DAILY_REQUESTS`, `AURI_DAILY_TOKENS`, the global cap), which already keep costs bounded. There's no subscription, entitlement or billing code. A paid tier would need Google Play Billing and real prices, and would be decided separately.
- **Messages from a deleted account keep their text** in the recipients' chats, with `sender: null` (the app shows "Deleted account"); attachments are deleted with the account. The conversation belongs to the recipients too, and this matches common messaging apps. The deletion page and privacy policy say so, and `test_messages_from_a_deleted_account_keep_their_text_without_attachments` holds it in place.

## ADR-047: Product analytics are anonymous daily totals
- The build prompt asks for privacy-conscious product analytics, preferably aggregate. VYRA stores only `DailyMetric` rows: a UTC day, a metric name, an optional breakdown (platform, post kind, provider, ...) and a number. There is no user column, no per-person event table and no third-party analytics SDK on the server, so there's nothing to export, delete or leak per person.
- Most metrics (sign-ups, posts, messages, AURI requests and tokens, reports, ...) are counted after midnight UTC from tables that already exist (`rollup.py`, Celery beat at 00:20; `manage.py analytics_rollup` recomputes any finished days). Rows deleted before the roll-up aren't counted, which is accepted: it's product insight, not accounting.
- The few things with no table (active users, translations, visual searches, Google/Apple sign-ins, account deletions) are counted live in the cache and copied in every 5 minutes. Copies only ever raise a total, so a Redis restart can't erase saved numbers. Counting never raises, so it can't break the request it counts.
- Active users are counted once per person per day, on sign-in or session refresh (the app refreshes its 15-minute token on open). "Already counted" is a cache marker keyed by an HMAC of the day and account id (`ANALYTICS_SALT`, default the secret key): no account id in the key, not linkable across days, expired after two days, never in the database.
- Only staff, or people granted `analytics.view_dailymetric`, can read them, with two-factor: `analytics/metrics/` and `analytics/daily/`, plus a read-only admin page. `ANALYTICS_ENABLED=false` stops the live counters.
- Not done on purpose: funnels, retention cohorts and per-person journeys, which would need an event trail. If they're ever needed, they need their own consent decision first.

## ADR-048: Pushes to Android carry only data; the app writes the notification
- The Android app has its own language setting, and must show nothing for an account that signed out on that phone. A push with a `notification` part is shown by Android itself while the app is in the background, so it would be in the server's language and could reach a phone that has since signed out. Android devices therefore get data-only messages (`PushMessage.data_only`); web and iOS devices still get finished notifications (ADR-015).
- The data holds the type, ids for the destination (and `community_slug`, since the app opens communities by address), and the names needed to write the text (`actor`, `group`, `community`, `mission`), plus the English `title` and `body` as a fallback. Still never what someone wrote.
- Collapsing uses a `tag` in the data and the app replaces its own notification, not FCM's `collapse_key`, which only keeps four per phone while it is offline.
- Data-only messages are sent at high priority so they arrive in Doze. Android may lower that for an app whose pushes rarely show anything; the app shows something for every one except when it is open, signed out, or for calls (not built yet).
- Checked on 2026-12-10 against the real "VYRA Dev" Firebase project on an emulator: follow, message request and message pushes arrived and opened the right screen.

## ADR-049: A new email address takes over only once it's confirmed
- Password resets go to the email, so whoever changes it can take the account. A change needs the password (two-factor isn't asked again), and the old address stays in use until the link sent to the new one is confirmed, so a typo can't lock anyone out.
- The waiting address is a row (`EmailChange`, one per person) and the signed link carries only its id. A new request, cancelling, or changing or resetting the password deletes the row, which ends the link. Rows are removed after `EMAIL_VERIFY_DAYS`.
- The old address gets an email when the change is asked for, while it can still be stopped, and again when it happens. The first doesn't name the new address. There is no undo link in the second; it points to support.
- The link uses the same address and endpoint as sign-up confirmation, so the app and the web page need nothing new. Sessions stay signed in.
- An address in use is refused by name, as at sign-up, but only after the password is checked. If someone takes the address while the link waits, confirming it fails and nothing changes.
- A linked Google or Apple account is not affected: it is matched by the provider's id, not the email (ADR-043).

## ADR-050: Posts are sent from a queue on the phone, and creating one can be repeated safely
- Sharing closes the form at once. The app keeps its own copy of the photos or video in its private storage and sends them with WorkManager, so an upload goes on when the person leaves the screen or the app, and waits for a connection when there is none.
- A phone that loses the server's answer can't know whether the post was made, so it has to send it again. `client_id` (random, made with the form) makes that safe for posts, reels and stories, as it already did for messages: the same author and id return the first one.
- Uploads not used within a day are deleted here (`cleanup_orphan_media`). If one is gone by the time the post is sent, the app uploads it again.
- Drafts use the same storage and stay on the phone only. Like everything else the app keeps, they are deleted on signing out.

## Scaling notes
- The API is stateless (JWT), so it can scale horizontally behind a load balancer.
- Throttle counters live in Redis.
- `CONN_MAX_AGE` keeps database connections open between requests. Add PgBouncer at scale.
- WebSockets run on uvicorn workers with the Redis channel layer. Scale socket servers horizontally; the per-user groups work across instances.
- Call media is peer-to-peer (or TURN). Live video runs on the SFU (LiveKit), which scales separately from Django; Django only issues tokens and stores metadata.
- Live chat fan-out goes per viewer through the socket groups (ADR-023). Move to a broadcast group per live for very large audiences.
