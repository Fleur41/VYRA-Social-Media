# VYRA API reference (v1)

Base URL: `/api/v1/` · Auth: `Authorization: Bearer <access token>` (all endpoints except those marked **public**).
Interactive docs: `/api/v1/docs/` · Machine-readable schema: [`openapi.yml`](openapi.yml) (`/api/v1/schema/`).

Each resource lives in its own app under `Backend/apps/<resource>/` (`models.py`, `services.py`, `selectors.py`,
`serializers.py`, `views.py`, `urls.py`, `tests/`).

## Conventions
- **Errors** always look like `{"error": {"code": "...", "message": "...", "details": {...}}}`.
- **Lists** use cursor pagination: `{"next": url|null, "previous": url|null, "results": [...]}`; `?page_size=` (max 50).
- **IDs** are UUIDs. Users are addressed by `username` in URLs.
- Hidden or unauthorized resources return **404** (never reveal private content exists); disallowed actions on visible resources return **403**.
- Every response carries `X-Request-ID` (send your own to correlate client logs).
- Rate limited (429): login/refresh 10/min, register 5/min, password reset 5/h, uploads 30/h, comments 60/min, follows 60/min, reports 20/h, translation 60/h, downloads 30/h, visual search 30/h, communities 10/day, community posts 30/h, opportunities 10/day, opportunity responses 30/h, lives 20/day, live chat 30/min.

## Health — `common/health.py`
| Method | Path | Notes |
|---|---|---|
| GET | `health/live/` | **public** – process is up |
| GET | `health/ready/` | **public** – database and Redis reachable (503 otherwise) |

`GET|POST /account/delete/` (outside `/api/v1/`) is a public web page, not JSON: the account-deletion link Google Play requires. Login + password + a confirm box delete the account immediately (suspended accounts too); 5 attempts per IP and per login per 15 minutes; CSRF-protected, no scripts, strict CSP.

`GET|POST /account/reset-password/?uid=…&token=…` and `GET|POST /account/verify-email/?token=…` are web pages too, for email links opened outside the app: opening one changes nothing until the form is sent. Point `PASSWORD_RESET_URL` and `EMAIL_VERIFY_URL` at them (or at App Links).

`GET /metrics` (outside `/api/v1/`) serves Prometheus metrics when `METRICS_ENABLED`, only with `Authorization: Bearer <METRICS_TOKEN>`; 404 otherwise.

## Auth — `apps/accounts`
| Method | Path | Body | Notes |
|---|---|---|---|
| POST | `auth/register/` | `username, email, password, birth_date (YYYY-MM-DD), accept_terms (must be true), display_name?` | **public** → `{user, tokens}`. 400 under `MIN_SIGNUP_AGE` (13); nothing is stored. Teens start private. Records acceptance of the current legal documents and emails a confirmation link |
| POST | `auth/login/` | `login` (username or email), `password` | **public** → `{user, tokens}`. With two-factor on, a correct password returns **401** `two_factor_required` with `details: {challenge, expires_in}` and no tokens |
| POST | `auth/2fa/verify/` | `challenge`, `code` (6-digit authenticator code or a recovery code) | **public** → `{user, tokens}`, tokens marked as two-factor. 400 `invalid_code` / `challenge_expired` (5 min, or after sign-out everywhere); 429 after 5 wrong codes in 15 min |
| GET | `auth/social/providers/` | – | **public** → `{google: bool, apple: bool}`: which sign-in buttons to show |
| POST | `auth/social/{google\|apple}/` | `id_token`, `nonce?`; for a new account also `username, birth_date, accept_terms, display_name?` | **public**. Linked account → 200 `{user, tokens}` (two-factor and suspensions apply as with a password). New account → 201. Without sign-up details 400 `signup_required` with `details: {missing, suggested_username, email, display_name}`; 409 `account_exists` if the email already has an account (sign in with the password and link it); 400 `email_required`; 401 `invalid_token`; 503 `provider_unavailable` when not configured |
| POST | `auth/token/refresh/` | `refresh` | **public** → new `{access, refresh}`; old refresh revoked |
| POST | `auth/logout/` | `refresh` | revoke this device |
| POST | `auth/logout-all/` | – | revoke every device (access tokens die immediately) |
| POST | `auth/password/change/` | `current_password, new_password` | signs out other devices, returns fresh tokens. Accounts made with Google or Apple (`me.has_password` false) leave out `current_password` to set their first password |
| POST | `auth/password/reset/` | `email` | **public**, always 202 |
| POST | `auth/password/reset/confirm/` | `uid, token, new_password` | **public** |
| POST | `auth/email/verify/` | – | email a new confirmation link → 202; 204 if already verified. 5/hour |
| POST | `auth/email/verify/confirm/` | `token` | **public**; the app opens `EMAIL_VERIFY_URL?token=…` and posts it. Also confirms a new address from `me/email/`. 400 for a bad, expired (3 days) or outdated link. Also a web page at `/account/verify-email/?token=…` (confirms on a button press) |

Sign-in sessions: send `X-Device-Name` (e.g. "Pixel 8"), `X-Platform` (`android`/`ios`/`web`) and `X-App-Version` on login and register so the device list can name the device. Every token carries the session id (`sid`); refreshing keeps the same session.

## My account — `apps/accounts`
| Method | Path | Notes |
|---|---|---|
| GET / PATCH | `me/` | profile incl. counts and `age_group` (`teen`, `adult`, `unknown`); PATCH `username, display_name, bio, website, location, is_private`, and `birth_date` once for accounts without one (never returned or shown to others) |
| PUT / DELETE | `me/avatar/` | multipart `avatar`; EXIF stripped |
| GET / PATCH | `me/settings/` | theme, app_language, translation_target_language, auto_translate, interests, notify_* , personalization_enabled, onboarding_completed, `allow_mentions_from` / `allow_tags_from` (`everyone` · `following` · `nobody`), `review_tags`, `home_feed_order` (`ranked` · `latest`), `archive_stories` (default off), `daily_limit_minutes` (5–1440) and `break_reminder_minutes` (5–180), both null = off and enforced by the app; `notify_communities`, `notify_live`, `notify_opportunities`, `notify_missions` (all default on); `recommendations_reset_at` is read-only |
| GET | `me/email/` | `{email, email_verified, pending: {email, expires_at} or null}` |
| POST | `me/email/` | `email`, `password` → 202 with the same body: a link goes to the new address, which takes over once it's confirmed (`auth/email/verify/confirm/` or the web page); the old address is told. 400 on `password` or `email` (in use, or already yours). Replaces an earlier request. Accounts without a password set one first. 10/hour |
| DELETE | `me/email/` | cancel the change: its link stops working. Changing or resetting the password does the same |
| POST | `me/email/resend/` | send the link again → 202; 404 when no change is waiting. Shares the 5/hour limit of `auth/email/verify/` |
| GET | `me/security-events/` | what happened to the account's security, newest first: `event_type` (sign-ins, wrong passwords and codes, password, email, two-factor and Google or Apple changes), `device_name`, `platform` (both empty when unknown), `ip_address`, `user_agent`, `created_at` |
| GET | `me/2fa/` | `{enabled, required, confirmed_at, recovery_codes_left}`; `required` is true for staff and moderators |
| POST | `me/2fa/setup/` | `password` → `{secret, otpauth_uri}` (show the URI as a QR code). Restarts an unfinished setup; 409 when already on |
| POST | `me/2fa/confirm/` | `code` → `{recovery_codes, access, refresh}`: 2FA is on, 10 single-use recovery codes are shown once, and this device gets two-factor tokens |
| POST | `me/2fa/disable/` | `password`, `code` (or a recovery code) → 204 |
| POST | `me/2fa/recovery-codes/` | `code` (authenticator only) → new `recovery_codes`; the old ones stop working |
| GET | `me/social-accounts/` | linked Google and Apple accounts: `provider, email, created_at, last_used_at` |
| POST | `me/social-accounts/{provider}/` | `id_token`, `nonce?` → 201: link it for sign-in. 409 `already_linked` if it's linked to another account |
| DELETE | `me/social-accounts/{provider}/` | 204; 409 `last_sign_in_method` when there's no password and nothing else linked |
| GET | `me/sessions/` | where you're signed in: `device_name, platform, app_version, ip_address, created_at, last_seen_at, is_current`, most recent first |
| DELETE | `me/sessions/{id}/` | sign that device out: refresh fails at once, its access token within the access lifetime, its push registration is removed. 404 for others' sessions |
| POST | `me/delete/` | `password` → permanent deletion |
| GET | `me/export/` | latest data export: `{status: pending/running/ready/failed/expired, size_bytes, expires_at, download_url, link_expires_in}`; 204 if none |
| POST | `me/export/` | `password` → 202, prepared in the background (push when ready). 409 while one is in progress, 429 within 24 h of the last |
| GET | `exports/{token}/` | **public**, signed, short-lived ZIP download (local storage; S3 uses pre-signed URLs) |

Age rules (`apps/accounts/age.py`, all configurable): teens (under `ADULT_AGE`, 18) only get messages from people they follow (others get 403, no message requests); going live needs `LIVE_MIN_AGE` (16); AURI needs `AURI_MIN_AGE` (18), otherwise 403 `auri_age_restricted`.

## Users & social graph — `apps/accounts`, `apps/social_graph`
| Method | Path | Notes |
|---|---|---|
| GET | `users/?search=` | search by username / display name |
| GET | `users/{username}/` | profile + `relationship` (follow, block, mute, `is_restricted`, close friend) + `can_view_content` |
| POST / DELETE | `users/{username}/follow/` | follow (or request if private) / unfollow or cancel → `{follow_status}` |
| GET | `users/{username}/followers/` | 403 if private and not following |
| GET | `users/{username}/following/` | 〃 |
| POST / DELETE | `users/{username}/block/` | block removes follows both ways |
| POST / DELETE | `users/{username}/mute/` | hide from my feed |
| POST / DELETE | `users/{username}/restrict/` | quietly limit someone, who isn't told: their new comments on your posts are seen only by them and you until you approve one; their messages (including your existing chat) go to your requests; they can't see when you've read messages; they can't mention or tag you |
| POST / DELETE | `users/{username}/close-friend/` | |
| POST / DELETE | `users/{username}/hide-story/` | hide your stories and highlights from them (they aren't told) |
| GET | `me/follow-requests/` | incoming requests |
| POST | `me/follow-requests/{username}/accept/` | |
| POST | `me/follow-requests/{username}/reject/` | |
| DELETE | `me/followers/{username}/` | remove a follower |
| GET | `me/blocked/` · `me/muted/` · `me/restricted/` · `me/close-friends/` · `me/story-hidden/` | |

## Posts & feed — `apps/posts`
| Method | Path | Notes |
|---|---|---|
| POST | `media/` | multipart `file, alt_text?` → media id (step 1). Videos start with `processing_status: pending`; the worker transcodes them to H.264 MP4 without metadata (shorter side ≤ 1080) and replaces the upload. Media objects carry `renditions: [{label, url, width, height, size}]`, largest first (720p and 480p when the source is bigger), so the app can pick a smaller file on slow or metered connections |
| GET / PATCH / DELETE | `media/{id}/` | poll processing status (`ready` / `failed` + `processing_error`) / PATCH `{alt_text}` to change the description, before or after posting / discard an unattached upload |
| POST | `posts/` | `caption, media_ids[], tags[]?, visibility, comments_enabled, allow_downloads, location_name, client_id?` (step 2). Sent again with the same `client_id`, it answers with the post made the first time; the same goes for reels and stories |
| GET / PATCH / DELETE | `posts/{id}/` | PATCH/DELETE author only; PATCH `is_archived` to archive; PATCH `tags` replaces the tagged people; PATCH `media_ids` (posts only) is everything the post shows from now on, in order: its own media and new uploads that are ready. Media left out is deleted for good, with the tags on it. An edit can't leave a post without both caption and media (400) |
| POST / DELETE | `posts/{id}/repost/` | `caption?`; only public posts of public accounts. DELETE undoes your repost (of the original, when given a repost) → `{repost_count}`. Posts carry `viewer_has_reposted` and `can_repost` |
| GET | `feed/?order=ranked\|latest` | me + people I follow; muted & hidden excluded. Ranked by default (or the `home_feed_order` setting), each post with a `reason`. Ranked pages use `?page=` and `?refresh=1`; latest uses `?cursor=`. Just follow `next` |
| GET | `users/{username}/posts/` | profile grid; `?kind=reel` for the Reels tab, `?kind=post` for the rest |
| GET | `me/archive/` | my archived posts |
| GET | `hashtags/{name}/posts/` | |

Visibility: `public` (everyone, or followers if the account is private), `followers`, `close_friends`.

Posts include `mentions: [{id, username}]` (the @names to turn into links) and `tags: [{user, media_id, x, y}]` (approved tags; `x`/`y` are 0–1 on that photo, or null). Comments include `mentions` too. `liked_by` lists up to 2 people you follow who liked the post, newest first (blocked and deactivated accounts left out), for "Liked by @a, @b and N others" with `like_count`; the full list is `posts/{id}/likes/`. `view_count` is shown to everyone on reels and only to the author on posts (null otherwise); `share_count` is the author's only.

## Interactions — `apps/interactions`
| Method | Path | Notes |
|---|---|---|
| POST / DELETE | `posts/{id}/like/` | idempotent → `{liked, like_count}` |
| GET | `posts/{id}/likes/` | who liked |
| GET / POST | `posts/{id}/comments/` | top-level, oldest first; POST `body, parent_id?` |
| GET | `comments/{id}/replies/` | |
| POST / DELETE | `comments/{id}/like/` | idempotent → `{liked, like_count}`; comments carry `like_count` and `viewer_has_liked`. Only the count is public; who liked a comment isn't listed |
| POST | `comments/{id}/approve/` | post author: show a restricted person's comment to everyone (`needs_approval` is true for these, and only you see it). On a thread, `pending_reply_count` says how many replies wait for you; `reply_count` leaves them out, except for the person who wrote them, who isn't told |
| PATCH / DELETE | `comments/{id}/` | edit: comment author; delete: comment or post author |
| POST / DELETE | `posts/{id}/save/` | bookmark |
| GET | `me/saved/` | most recently saved first |
| POST / DELETE | `posts/{id}/hide/` | "Not interested" |

## Notifications — `apps/notifications`
| Method | Path | Notes |
|---|---|---|
| GET | `notifications/` | verbs: follow, follow_request, follow_accepted, like, comment, reply, `comment_like` (`notify_likes`), repost, mention, comment_mention, tag, tag_request (the last four follow `notify_mentions`), `story_reaction` (`notify_likes`), `community_join_request` (to moderators and up; removed for all of them once someone decides or the person cancels), `community_join_approved` and `community_comment` (`notify_communities`), `live_started` (followers, or members for a community live, who can watch and haven't muted the host; `notify_live`; removed when the live ends), `opportunity_response` (`notify_opportunities`; never includes the note), `mission_completed` (`notify_missions`). Each row carries the ids the app needs: `post_id, comment_id, story_id, community_slug, community_name, community_post_id, live_session_id, opportunity_id, mission_enrollment_id, mission_title`. `actor` is null for VYRA's own notifications (join approved, mission completed). `post_thumbnail_url` is the post's first picture (a repost's original), null once you can no longer see the post; `follow_state` (`none`/`pending`/`following`) is set on follow and follow_accepted for a Follow back button, null on the rest. Declining a join request is silent |
| GET | `notifications/unread-count/` | `{unread}` |
| POST | `notifications/{id}/read/` · `notifications/read-all/` | |
| POST | `devices/` | register an FCM token `{token, platform (android/ios/web), app_version?, locale?}` |
| DELETE | `devices/{id}/` | unregister on sign-out |

## Moderation — `apps/moderation`
| Method | Path | Notes |
|---|---|---|
| GET / POST | `reports/` | POST `target_type, target_id (uuid, or username for user), reason, details?`. Types: `post, comment, user, community, community_post, community_comment, live, live_comment, opportunity, auri_message` (your own AURI replies only), `story` (a live story you can see; kept past 24 hours until the report is decided; removal hides it, reversible on appeal while it still exists), `message` (a message someone else sent in a chat or request you're in; only that message is sent to moderators, and removing it works like unsending). Reporting the same open target twice returns the first report. 400 if you can't see the target |
| GET | `me/moderation/` | decisions about my account or content: `kind, reason, note, content, expires_at, reversed_at, appeal, can_appeal` (never who reported) |
| POST | `me/moderation/{action_id}/appeal/` | `{message}`; once per decision, within `MODERATION_APPEAL_DAYS` (30); 409 otherwise |
| POST | `moderation/suspension/` | **public**, `{token}` or `{login, password}` → `{suspended, action}`; 404 if the details don't match a suspended account or the token is over 30 minutes old. Throttle: `auth_login` |
| POST | `moderation/suspension/appeal/` | **public**, `{token, message}` or `{login, password, message}` → 201 |

A suspended account's sign-in returns `403 account_suspended` (only with the right password, or a linked Google or Apple account), with `details.suspension_token` for the two suspension endpoints.

### Staff queue (`is_staff` or the `moderation.review_report` permission; 403 otherwise)
The token must come from a two-factor sign-in (`mfa` claim); otherwise 403 `two_factor_required` (`STAFF_REQUIRE_2FA`).
| Method | Path | Notes |
|---|---|---|
| GET | `moderation/queue/?status=&target_type=&reason=` | oldest first; default `open` + `reviewing`. Items carry `content_snapshot`, `reported_user`, `open_reports_on_target`, `prior_actions_against_user`, `target_exists`; never the reporter |
| GET | `moderation/queue/{id}/` | |
| POST | `moderation/queue/{id}/claim/` | → `reviewing`, assigned to you |
| POST | `moderation/queue/{id}/resolve/` | `{decision, note?, internal_note?, suspend_days?}` → `{report, action}`. Decisions: `dismiss` (also publishes a listing held by the scam check), `confirm` (right, but nothing to enforce, e.g. AURI replies), `remove_content`, `warn`, `suspend` (signs out every device; empty `suspend_days` = until lifted; not for staff), `end_live`. Resolves every open report on the same target; 409 if already resolved |
| GET | `moderation/appeals/?status=open` | with the original decision and its internal note |
| POST | `moderation/appeals/{id}/decide/` | `{decision: uphold\|overturn, note?}`; overturning restores the content or lifts the suspension. 403 if you made the original decision |

## Reels — `apps/reels`
A reel is a post with `kind: "reel"` (one video), so likes, comments, saves, reports and translation use the post endpoints.
| Method | Path | Notes |
|---|---|---|
| GET | `reels/?order=ranked\|latest` | vertical feed (visible reels; muted accounts and hidden reels excluded). Ranked by default with a `reason`, and your own reels left out; `latest` is newest first and includes them |
| POST | `reels/create/` | `media_id` (processed video), `caption, audio_id?, allow_audio_reuse, visibility, comments_enabled, allow_downloads, tags?, client_id?` (as in `posts/`). People tagged, or mentioned in the caption, are told once the video is ready |
| GET | `reels/{id}/` | reel + `audio` attribution |
| GET / PATCH | `audio/{id}/` | sound details; PATCH (creator only) `title, allow_reuse, allow_download` |
| GET | `audio/{id}/reels/` | reels using this sound |

Without `audio_id`, the reel's own soundtrack becomes a new "Original audio" after processing. With it, once the video is processed the worker puts that sound in place of the video's own (cut or padded with silence to the video's length, in every version of the file); if that fails, the reel keeps its own sound and still credits the one chosen.

## Stories — `apps/stories`
Stories expire after 24 hours. Expired stories are never returned here, and they're purged every 15 minutes unless they're in a highlight or the author turned on `archive_stories`.
| Method | Path | Notes |
|---|---|---|
| POST | `stories/` | multipart `file, caption?, alt_text?, audience (followers/close_friends), allow_reactions, allow_replies, client_id?`. Video stories (≤ `MAX_STORY_VIDEO_SECONDS`, 60) start `processing_status: pending` and are visible only to you until the worker has transcoded them |
| GET | `stories/tray/` | Home circles: `[{user, has_unseen, latest_at, story_count}]`, me first |
| GET | `users/{username}/stories/` | active stories, oldest first |
| GET / DELETE | `stories/{id}/` | `view_count` is shown only to the author |
| POST | `stories/{id}/view/` | mark seen (once per viewer) |
| GET | `stories/{id}/viewers/` | author only, with each viewer's reaction |
| POST / DELETE | `stories/{id}/react/` | `emoji` is one of ❤️ 😂 😮 😢 🔥 👏 🙏 😍. DELETE also removes the notification |
| POST | `stories/{id}/reply/` | `{body, client_id?}` → 201 with the sent message (`kind: story_reply`). Goes to the author's direct chat under the usual rules (a request if they don't follow you; 403 if they don't take requests or `allow_replies` is off). In chats, `story` is `{id, is_available, media_type, media_url, author}` while the reader can still see the story, then `is_available: false` with nulls |

## Highlights — `apps/highlights`
Highlights keep chosen stories on your profile after the 24 hours, with the same privacy as your profile's posts. Close-friends stories in a highlight are shown only to your current close friends; a highlight with nothing you may see doesn't appear. Highlight views aren't recorded.

| Method | Path | Notes |
|---|---|---|
| GET | `users/{username}/highlights/` | profile circles: `[{id, title, cover_url, cover_media_type, story_count, position, created_at}]` |
| POST | `highlights/` | `{title (≤30), story_ids[], cover_story_id?}`: your own active or archived stories; up to 100 highlights |
| GET / PATCH / DELETE | `highlights/{id}/` | GET adds `stories` (story objects, in order). PATCH (owner): `title`, `story_ids` (full new order), `cover_story_id`, `position` |
| POST | `highlights/{id}/stories/` | `{story_ids}` appended; up to 100 per highlight |
| DELETE | `highlights/{id}/stories/{story_id}/` | remove one; an expired story in no other highlight (and with no archive) is deleted right away |
| GET | `me/stories/archive/` | your stories past 24 hours that are still kept, newest first |

## Translation — `apps/translation`
| Method | Path | Notes |
|---|---|---|
| POST | `translate/` | `target_type (post/comment), target_id, target_language?, source_language?` → `translated_text, original_text, source_language, is_machine_translation, notice` |
| POST | `translations/{id}/feedback/` | `rating (good/bad/offensive), comment?` |
| GET | `languages/` | **public** – supported languages with an `rtl` flag |

Returns `503 translation_unavailable` when no provider is configured or reachable; show the original. Originals are never modified.

## Downloads & long-press actions — `apps/downloads`
| Method | Path | Notes |
|---|---|---|
| GET | `posts/{id}/actions/` | `[{action, enabled, reason}]` for: save, download_media, download_audio, translate_caption, find_similar, share, report, not_interested |
| POST | `posts/{id}/download/` | the creator must allow downloads → `{items:[{url, filename, media_type}], expires_in, attribution}` |
| POST | `posts/{id}/download-audio/` | original audio only, and the creator must allow it |
| GET | `downloads/{token}/` | signed file link (no bearer token needed; it expires, and permission is re-checked) |

Denials return 403 with `error.details.reason`: `creator_disabled_downloads`, `creator_disabled_audio_download`, `audio_not_licensed_for_export`, `no_audio`, `no_media`.

## Visual search — `apps/visual_search`
| Method | Path | Notes |
|---|---|---|
| GET | `posts/{id}/similar/` | "Find similar" from a post's image or video thumbnail |
| POST | `visual-search/` | multipart `image` — analysed in memory, **not stored** |

Response: `{results: [{similarity, matched_media_id, post}], related_hashtags, privacy_notice}`. Only public posts the viewer may see are searched.

## Messaging — `apps/messaging`
| Method | Path | Notes |
|---|---|---|
| GET | `conversations/?box=inbox\|requests` | most recent first; `unread_count`, `last_message`, `is_muted`, `my_status`, `my_role` |
| POST | `conversations/direct/` | `{username}` opens or reuses the 1:1 chat |
| POST | `conversations/group/` | `{title, usernames[2..63]}` |
| GET / PATCH | `conversations/{id}/` | PATCH `{title}` (admins only) |
| GET / POST | `conversations/{id}/messages/` | newest first (cursor). POST `{body?, attachment_id?, reply_to_id?, shared_post_id?, client_id?}`: 201 when new, 200 when it's a retry with the same `client_id`. Throttle: `messages` |
| POST | `conversations/{id}/read/` | marks read and emits `conversation.read`, unless receipts are off |
| POST | `conversations/{id}/accept/` · `decline/` | message requests (declining is silent) |
| POST | `conversations/{id}/leave/` · `clear/` | leave or delete the chat · hide the history for me |
| POST / DELETE | `conversations/{id}/mute/` | |
| POST | `conversations/{id}/members/` | `{usernames}` (admins only) |
| DELETE | `conversations/{id}/members/{username}/` | admins only |
| POST | `messages/attachments/` | multipart `file`. Images (EXIF stripped), video, PDF/Office/zip; voice notes `kind=voice, duration_seconds` (≤ 5 min). Videos come back `processing_status: pending`; you can send them right away, and the worker transcodes them (metadata dropped). When done, members get a `message.updated` event |
| GET | `messages/attachments/{id}/` | file stream, for members only. 409 for others while a video is `pending` or `failed`: they only ever get the processed file |
| POST / DELETE | `messages/{id}/react/` | `{emoji}` (one of ❤️ 😂 😮 😢 🔥 👍 🙏 😍) |
| POST | `messages/{id}/unsend/` | sender only, within 15 minutes |
| POST | `messages/{id}/hide/` | delete for me |

Message translation: `POST translate/ {target_type: "message", target_id, target_language}`. Members only, and only when the user asks; messages are never auto-translated.

## Calls — `apps/calls`
| Method | Path | Notes |
|---|---|---|
| POST | `conversations/{id}/calls/` | `{kind: audio\|video}`; 409 if a call is already live. Throttle: `calls` |
| GET | `calls/` | call history |
| GET | `calls/{id}/` | |
| POST | `calls/{id}/accept/` · `decline/` · `leave/` | `leave` by the caller while ringing gives `missed` |
| GET | `calls/ice-servers/` | `{ice_servers, turn_configured, ttl_seconds}` for `RTCPeerConnection` |

## Communities — `apps/communities`
Roles: `owner` > `admin` > `moderator` > `member`. Public communities are readable by everyone; private ones can be found, but posts and members are members-only (403 `Join this community...`).

| Method | Path | Notes |
|---|---|---|
| GET / POST | `communities/?q=&topic=&mine=true` | discover; POST `{slug, name, description?, rules?, topics[≤5]?, visibility: public\|private}` → you're the owner. Throttle: `communities` |
| GET / PATCH / DELETE | `communities/{slug}/` | `viewer_membership {role, status}` or null. PATCH: admins; making a private community public admits pending requests (and clears the moderators' notifications about them). DELETE: owner |
| POST | `communities/{slug}/join/` · `leave/` | public → `active`, private → `pending`; banned → 403; the owner can't leave (409) |
| GET | `communities/{slug}/members/?role=&q=` | newest first; `role` is one role, or `team` for everyone above `member`; `q` searches username and name |
| GET | `communities/{slug}/requests/` | moderators+ |
| POST | `communities/{slug}/requests/{username}/approve/` · `decline/` | moderators+ |
| POST | `communities/{slug}/members/{username}/role/` | `{role: admin\|moderator\|member}`; only below your own role |
| POST | `communities/{slug}/members/{username}/remove/` | `{ban?, reason?}`; moderators+, only people below you |
| GET / DELETE | `communities/{slug}/bans/` · `bans/{username}/` | list bans · unban |
| POST | `communities/{slug}/transfer/` | owner: `{username}`; you become an admin |
| GET | `communities/{slug}/mod-log/` | moderators+: every moderation action |
| GET / POST | `communities/{slug}/posts/?include_removed=&removed=` | members post `{body, link_url?}`. Moderators: `include_removed=true` adds removed posts, `removed=true` lists only those. Throttle: `community_posts` |
| GET | `communities/{slug}/posts/pinned/` | up to 3 |
| GET / PATCH / DELETE | `community-posts/{id}/` | edit/delete: the author |
| POST | `community-posts/{id}/remove/` · `restore/` | moderators+, `{reason?}` |
| POST / DELETE | `community-posts/{id}/pin/` | moderators+; 409 past 3 pins |
| GET / POST | `community-posts/{id}/comments/` | oldest first; members comment |
| DELETE | `community-comments/{id}/` | the author |
| POST | `community-comments/{id}/remove/` | moderators+ |

## Opportunities and events — `apps/opportunities`
Kinds: `collaboration, project, learning, event, creator_partnership, volunteer` (no job listings). Each listing carries `provenance {organizer, organizer_joined_at, organizer_verified, community, external_domain}` and a fixed `safety_notice`. Listings whose text matches a scam pattern (fees to apply, untraceable payments, requests for credentials, guaranteed income) are saved as `under_review`, visible only to the organizer, and filed in the staff queue.

| Method | Path | Notes |
|---|---|---|
| GET / POST | `opportunities/` | filters: `q, kind, location_type, topic, community, is_paid, starts_after, starts_before, include_past, status (open\|closed)`. POST `{kind, title, description, topics?, community?, location_type, location_text (unless remote), timezone (IANA), starts_at (events), ends_at?, apply_by?, is_paid, compensation?, external_url (https)?, accessibility_notes?}`. Throttle: `opportunities` |
| GET / PATCH / DELETE | `opportunities/{id}/` | organizer edits. New wording goes through the scam check again (closed listings too); a held listing stays held after edits. A new deadline or start brings a new reminder to those who asked for one |
| POST | `opportunities/{id}/close/` · `reopen/` | organizer |
| POST / DELETE | `opportunities/{id}/save/` | `{remind?}`: one push `OPPORTUNITY_REMINDER_LEAD_HOURS` (24) before the deadline, or the start. Saving again changes the reminder; `viewer_remind` says how it is set |
| POST / DELETE | `opportunities/{id}/respond/` | `{message?}`, only the organizer sees it; 409 when closed or past `apply_by`. Throttle: `opportunity_responses` |
| GET | `opportunities/{id}/responses/` | organizer only |
| GET | `me/opportunities/` · `me/opportunities/saved/` · `me/opportunities/responses/` | |

## Live — `apps/live`
Video goes through the media server (LiveKit), never Django. `LIVE_PROVIDER=disabled` (default) gives `503 live_unavailable` on start and join, and nothing changes. Lives aren't recorded; every session carries `recording {recorded: false, chat_retention_days, notice}`. Audiences: `public` (followers only for private accounts), `followers`, `community` (active members).

| Method | Path | Notes |
|---|---|---|
| GET / POST | `lives/?status=live\|scheduled&community=&host=` | `scheduled`: lives with a time set, soonest first, until an hour after it (the host's own stay longer). POST `{title, audience?, community? (slug, for community lives), scheduled_for? (still to come), chat_enabled?}` → `scheduled`. Throttle: `lives` |
| GET / PATCH / DELETE | `lives/{id}/` | PATCH (host) `{title?, chat_enabled?, scheduled_for? (before it starts)}`; DELETE cancels a live that hasn't started |
| POST | `lives/{id}/start/` | host → `{session, credentials {url, token, expires_in}}` (publish). One live per host (409). Community lives: 403 if the host is no longer a member |
| POST / DELETE | `lives/{id}/reminder/` | for a planned live, not the host: one push `LIVE_REMINDER_LEAD_MINUTES` (15) before it, and "is live now" when it starts, also without following the host. `viewer_remind` says how it is set. The host is always reminded. A new time brings a new reminder |
| POST | `lives/{id}/join/` | → watch-only credentials; 409 unless on air |
| POST | `lives/{id}/leave/` · `end/` | `end`: host |
| GET | `lives/{id}/viewers/` | host only |
| POST | `lives/{id}/viewers/{username}/remove/` | host: kicks them from the room; they can't rejoin |
| GET / POST | `lives/{id}/comments/` | chat (on air, chat enabled). Throttle: `live_comments` |
| DELETE | `live-comments/{id}/` | author or host |

The reminder push is `{"type": "live_reminder", "live_session_id", "starts_at", "actor"?, "channel": "general"}`; without `actor` it's the receiver's own live.

`live/webhooks/livekit/` is called by LiveKit, not the app (signed; 403 otherwise).

Lives end automatically after `LIVE_MAX_HOURS` (4); scheduled lives that never start end a day later.

## Real-time — WebSocket `ws(s)://<host>/ws/`
Authenticate with the `Authorization: Bearer <access JWT>` header. Browsers can't set it, so they use `?token=<access JWT>`. An `Origin` header with an allowed host is required.
Close codes: `4401` bad or revoked token, `4403` token expired (reconnect with a fresh token).

| Direction | Message |
|---|---|
| client → server | `{"action":"ping"}` → `pong` |
| client → server | `{"action":"typing","conversation_id","is_typing"}` (active members only) |
| client → server | `{"action":"call.signal","call_id","to","signal":"offer\|answer\|ice_candidate","payload":{...}}` |
| server → client | `connected`, `message.new` (also system messages such as "X left"), `message.updated` (a video attachment finished processing), `message.unsent`, `message.reactions`, `conversation.read`, `typing`, `call.incoming`, `call.updated`, `call.signal`, `live.updated`, `live.comment`, `live.comment_removed`, `live.removed`, `error` |

Every event has the shape `{"type": ..., "data": {...}}`. Attachment URLs in socket events are relative paths; join them to the API host.

The server passes `call.signal` payloads through without reading them. VYRA's clients agree on these, so any two of them can talk:
- `offer` and `answer`: `{"type": "offer"|"answer", "sdp": "..."}`; `ice_candidate`: `{"candidate", "sdpMid", "sdpMLineIndex"}`, the browser's `RTCIceCandidate` fields.
- Each pair of people in a call has its own connection (a mesh). Of the two, the one whose user id sorts first sends the offer, as soon as both have joined, so two offers never cross.
- ICE candidates can arrive before the offer or answer they belong to; clients keep them until then.

Pushes for calls, so a phone can ring while the app is closed. Both expire after `CALL_RING_SECONDS`, so a phone that was offline doesn't ring for a call that's over:
- `{"type": "call", "call_id", "kind": "audio"|"video", "actor": "<caller's username>", "channel": "calls"}` to everyone invited.
- `{"type": "call_ringing_stopped", "call_id", "channel": "calls"}`, Android only, data only: stop ringing. Sent to everyone still invited when nobody answered (the caller gave up, or time ran out), and to the person's own other phones when they answer or decline.

## AURI — `apps/auri`
| Method | Path | Notes |
|---|---|---|
| GET | `auri/status/` | `{available, enabled_for_you, age_restricted, provider, model, usage, save_history, personalization_enabled}`, for the AI status chip |
| — | AURI tool `trending_topics` | read-only: trending hashtags (public counts) and Explore topics, for "Find trending topics" |
| GET | `auri/context/` | exactly what AURI is told about you, plus what it never sees |
| GET / POST | `auri/sessions/` | conversations, newest first |
| GET / PATCH / DELETE | `auri/sessions/{id}/` | rename or delete |
| POST | `auri/sessions/{id}/clear/` | delete the messages, keep the conversation |
| DELETE | `auri/history/` | delete all conversations; pending drafts are cancelled |
| GET / POST | `auri/sessions/{id}/messages/` | POST `{content}` → `{user_message, assistant_message}` (201). Status: `complete`, `truncated`, `refused`, `failed` or `stopped` |
| POST | `auri/sessions/{id}/messages/stream/` | SSE: `delta {text}`, `action {draft}`, `done {assistant_message}`, `error {code, message}`. Close the connection to stop. |
| POST | `auri/messages/{id}/retry/` | regenerate the latest reply |
| POST | `auri/messages/{id}/feedback/` | `{rating: up\|down\|report, note?}` |
| GET | `auri/actions/?status=proposed` | drafts waiting for you |
| GET / PATCH | `auri/actions/{id}/` | PATCH `{caption?, visibility?}` (post), `{body?}` (message, shared post; may be empty for a shared post) or `{message?}` (opportunity response, may be empty). Kinds: `create_post`, `send_message`, `follow_user`, `join_mission`, `join_community`, `respond_opportunity`, `share_post` |
| POST | `auri/actions/{id}/confirm/` | runs it for real: 200 `confirmed` with `result`, or the real error status with `failed` and `error`; 409 if not pending |
| POST | `auri/actions/{id}/cancel/` | |
| POST | `auri/tools/captions/` | `{description, tone, language}` → `{captions[3], hashtags[]}` |
| POST | `auri/tools/ideas/` | `{topic, days ≤14, language}` → `{ideas: [{day, title, description, format}]}` |
| POST | `auri/tools/alt-text/` | `{media_id, language?, note?}` → `{alt_text, media_id, ai_generated}` for one of your own uploads (a video uses its thumbnail; 400 until it has one). Nothing is saved; 404 for others' media |
| GET | `posts/{id}/why/` | "Why am I seeing this?": `{reasons, controls, personalization_enabled}`, built from the same signals the feeds rank with (apps/recommendations), no AI |

Chat tools AURI can call (all read-only or draft-only): `search_public_posts`, `trending_topics`, `list_missions`, `get_my_profile`, `search_communities`, `search_opportunities`, and `propose_post`, `propose_message`, `propose_follow`, `propose_mission`, `propose_join_community`, `propose_opportunity_response`, `propose_share_post`.

Errors: `503 auri_unavailable` (AI not configured), `503 auri_budget_exhausted`, `429 auri_quota_exceeded`, `403 auri_disabled`, `502 auri_failed` (content tools). Throttle: `auri`.

## Missions — `apps/missions`
| Method | Path | Notes |
|---|---|---|
| GET | `missions/?category=` | catalogue (create, learn, language, community, career) |
| GET | `missions/suggested/` | `{personalized, explanation, results: [... matched_interests]}` |
| GET | `missions/{slug}/` | goal, steps, resources, reward |
| POST | `missions/{slug}/join/` | `{reminders_enabled?, reminder_hour_utc?}`; 409 if already open |
| GET | `me/missions/?status=` | enrollments with `percent_complete`, `next_step`, `progress`, `is_overdue` |
| GET / PATCH | `me/missions/{id}/` | PATCH reminders |
| POST | `me/missions/{id}/pause/` · `resume/` · `cancel/` | |
| POST | `me/missions/{id}/steps/{step_id}/complete/` | manual steps only; the others complete from real activity |
| GET | `me/points/` | `{total, recent[≤50]}`. A completed mission pays its `reward_points` once per person, ever (rejoining doesn't pay again). Points have no cash value and can't be spent yet |

## Your activity — `apps/activity`
Only ever about yourself. Lists leave out posts you can no longer see.

| Method | Path | Notes |
|---|---|---|
| GET | `me/activity/likes/` | posts you liked, most recent like first |
| POST | `me/activity/likes/remove/` | `{post_ids[≤100]}` unlike in bulk → `{removed}` |
| GET | `me/activity/comments/` | your comments and replies, newest first, each with its post's `post_author` and `post_thumbnail_url` (null without a picture) |
| POST | `me/activity/comments/remove/` | `{comment_ids[≤100]}` delete your own in bulk → `{removed}` |
| GET / DELETE | `me/activity/viewed/` | posts you saw recently (90 days); DELETE forgets them (feeds stop sinking them; view counts don't change) |
| GET | `me/activity/not-interested/` | posts you marked Not interested; undo with `DELETE posts/{id}/hide/` |
| GET / POST | `me/activity/time/` | last 7 days of time in the app, today, daily average and your limits. POST `{date, seconds}`: the app's running total for its local date (today or yesterday); the highest value wins, so retries are safe, and the answer's seven days end at that date. Kept 90 days |

## Legal documents — `apps/legal`
Staff publish each version of the Terms, Privacy Policy and Community Guidelines in the admin (text lives at `url`).

| Method | Path | Notes |
|---|---|---|
| GET | `legal/` | **public**: current version of each document (for the sign-up screen and Settings) |
| GET | `me/legal/` | `{acceptance_required, pending[], current[]}`. When `acceptance_required`, show the accept screen with each pending document's `summary_of_changes` |
| POST | `me/legal/accept/` | `{document_ids}` (current versions only) → the same status |

## Report a problem — `apps/support`
For bugs and account issues. Abuse goes through `reports/`.

| Method | Path | Notes |
|---|---|---|
| POST | `support/problems/` | multipart or JSON: `category` (`bug` · `account` · `privacy` · `feedback` · `other`), `description` (10–2000), `screenshot?` (EXIF removed), `app_version?, device_model?, os_version?` → 201. 10/hour |
| GET | `me/problems/` | your reports with `status` and the team's `reply`. Closed reports are deleted after a year |

## Views, shares and insights — `apps/insights`
| Method | Path | Notes |
|---|---|---|
| POST | `views/` | `{post_ids[≤50], source}`: posts that were on screen (at least half visible for 1 s; a reel after 1 s of play). `source`: feed · reels · explore · profile · search · hashtag · shared · other. Returns `{counted}`; each person counts once per post, your own posts and posts you can't see never count. Throttled (`THROTTLE_VIEWS`) |
| POST | `posts/{id}/share/` | `{channel: external \| copy_link}` when the share sheet is used or the link copied; returns `{share_url}` (`POST_SHARE_URL`). Sending a post in a chat counts automatically. One share per person, post and channel; the author's own shares don't count |
| GET | `posts/{id}/insights/` | author only: views, likes, comments, reposts, saves, shares, `shares_by_channel`, `recent_views_by_source`, `recent_views_from_followers` (over the last `VIEW_RETENTION_DAYS`) |

Who viewed a post is never shown to anyone. View records are deleted after 90 days (the counts stay), and posts you saw in the last 7 days rank lower in Home, Reels and Explore.

## Recommendations — `apps/recommendations`
Home, Reels and Explore rank by relevance, recency and diversity, not engagement alone (ADR-034). Your interests and your own likes, comments, saves and "Not interested" choices count only when `personalization_enabled` is on, and only since your last reset. Private messages and AURI chats are never used.

| Method | Path | Notes |
|---|---|---|
| GET | `me/recommendations/` | what shapes your recommendations now: personalization, interests, feed order, reset time, activity window, number of accounts with activity, "Not interested" count, and `never_used` |
| POST | `me/recommendations/reset/` | `{clear_interests?, clear_not_interested?}` (both false by default). Past activity stops counting immediately; returns the summary |

## Mentions and tags — `apps/tagging`
@mentions in captions and comments are linked and notified only when the person allows it (`allow_mentions_from`), hasn't blocked you and can see the post; otherwise the text stays plain and you aren't told why. Editing only notifies people newly mentioned, and removing a mention withdraws its notification. Narrowing a post's audience drops mentions of people who can no longer see it.

| Method | Path | Notes |
|---|---|---|
| GET | `mentions/suggest/?q=&for=mention\|tag` | up to 10 accounts that accept a mention (or tag) from you, people you follow first |
| GET / PUT | `posts/{id}/tags/` | GET: approved tags (the author and the tagged person also see `pending`). PUT (author only): `{tags: [{username, media_id?, x?, y?}]}` replaces the list; up to 20 people |
| DELETE | `posts/{id}/tags/me/` | remove yourself. Final: the author can't tag you on that post again |
| POST | `posts/{id}/tags/me/approve/` | approve a pending tag (when `review_tags` is on) |
| GET | `me/tags/pending/` | tags waiting for your approval: `post_id, post_thumbnail_url, tagged_by, created_at`, newest first |
| GET | `users/{username}/tagged/` | the profile's Tagged tab: approved tags on posts you can see; same privacy as the profile grid |

Every refused tag gives the same 400 error, `"You can't tag @name."`, whether the account doesn't exist, has blocked you, doesn't accept tags from you, can't see the post or removed themselves. That way tagging can't be used to probe someone's settings.

## Search — `apps/search`
Ranked lists use page numbers (`?page=`, `page_size` ≤ 50, at most 50 pages) and return `{next, previous, results}` without a total count. All search endpoints need `q` (2–100 characters) and are rate limited (`THROTTLE_SEARCH`, 120/min). On PostgreSQL matching is typo-tolerant (pg_trgm); elsewhere it's substring matching.

| Method | Path | Notes |
|---|---|---|
| GET | `search/?q=` | top results: `{query, users (5), hashtags (5), communities (5), posts (10)}` |
| GET | `search/users/?q=` | exact match, then accounts you follow, then best match. `@name` works |
| GET | `search/hashtags/?q=` | `{name, post_count}`; counts public posts only, and tags used only on private posts never appear |
| GET | `search/communities/?q=` | name or slug; communities you're banned from are left out |
| GET | `search/posts/?q=` | captions or hashtags of posts you can see (mutes and hidden posts excluded). `#tag` means exactly that tag |

## Explore — `apps/search`
Every post item adds `reason` (e.g. "Trending now", "Because you're interested in #music", "From an account you follow"). Only public original posts with media from other accounts appear; muted, blocked and hidden content never does. The ranked order is kept for `EXPLORE_CACHE_SECONDS` (5 min) so pages are stable; `?refresh=1` on page 1 re-ranks (pull to refresh).

| Method | Path | Notes |
|---|---|---|
| GET | `explore/` | For You: engagement and recency, interests boosted only with personalization on, accounts you follow ranked lower, one creator spread out |
| GET | `explore/trending/` | the last `TRENDING_WINDOW_HOURS` (48), not personalized |
| GET | `explore/reels/` | popular reels (reel shape plus `reason`) |
| GET | `explore/hashtags/` | trending hashtag tiles: `{name, post_count, recent_post_count, account_count, cover_url}`. A tag trends only when `TRENDING_MIN_ACCOUNTS` (3) different accounts use it |
| GET | `explore/topics/` | topic tabs after For You and Trending: `[{slug, name}]` (staff-curated in the admin) |
| GET | `explore/topics/{slug}/` | ranked posts carrying any of the topic's hashtags; 404 for an unknown topic |

## Product analytics — `apps/analytics`
Anonymous daily totals (ADR-047); no per-person data. Staff (or `analytics.view_dailymetric`) with a two-factor sign-in only: 403 otherwise, `two_factor_required` without the second factor.

| Method | Path | Notes |
|---|---|---|
| GET | `analytics/metrics/` | every metric: `{name, description, source (rollup\|counter), dimensions}` |
| GET | `analytics/daily/` | `?metrics=signups,active_users` (required), `start`, `end` (UTC days, inclusive; default the last 30 days, at most 366), `breakdown=true` for platform/kind/provider splits → `{start, end, series: [{metric, dimension, points: [{date, value}]}]}`. Every day is listed; `value` is null when not computed yet. 400 for unknown metrics or a bad range |
