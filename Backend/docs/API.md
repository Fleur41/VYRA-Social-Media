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
- Rate limited (429): login/refresh 10/min, register 5/min, password reset 5/h, uploads 30/h, comments 60/min, follows 60/min, reports 20/h.

## Health — `common/health.py`
| Method | Path | Notes |
|---|---|---|
| GET | `health/live/` | **public** – process is up |
| GET | `health/ready/` | **public** – DB reachable (503 otherwise) |

## Auth — `apps/accounts`
| Method | Path | Body | Notes |
|---|---|---|---|
| POST | `auth/register/` | `username, email, password, display_name?` | **public** → `{user, tokens}` |
| POST | `auth/login/` | `login` (username or email), `password` | **public** → `{user, tokens}` |
| POST | `auth/token/refresh/` | `refresh` | **public** → new `{access, refresh}`; old refresh revoked |
| POST | `auth/logout/` | `refresh` | revoke this device |
| POST | `auth/logout-all/` | – | revoke every device (access tokens die immediately) |
| POST | `auth/password/change/` | `current_password, new_password` | signs out other devices, returns fresh tokens |
| POST | `auth/password/reset/` | `email` | **public**, always 202 |
| POST | `auth/password/reset/confirm/` | `uid, token, new_password` | **public** |

## My account — `apps/accounts`
| Method | Path | Notes |
|---|---|---|
| GET / PATCH | `me/` | profile incl. counts; PATCH `username, display_name, bio, website, location, is_private` |
| PUT / DELETE | `me/avatar/` | multipart `avatar`; EXIF stripped |
| GET / PATCH | `me/settings/` | theme, app_language, translation_target_language, auto_translate, interests, notify_* , personalization_enabled, onboarding_completed |
| GET | `me/security-events/` | login/logout/password audit trail |
| POST | `me/delete/` | `password` → permanent deletion |

## Users & social graph — `apps/accounts`, `apps/social_graph`
| Method | Path | Notes |
|---|---|---|
| GET | `users/?search=` | search by username / display name |
| GET | `users/{username}/` | profile + `relationship` + `can_view_content` |
| POST / DELETE | `users/{username}/follow/` | follow (or request if private) / unfollow or cancel → `{follow_status}` |
| GET | `users/{username}/followers/` | 403 if private and not following |
| GET | `users/{username}/following/` | 〃 |
| POST / DELETE | `users/{username}/block/` | block removes follows both ways |
| POST / DELETE | `users/{username}/mute/` | hide from my feed |
| POST / DELETE | `users/{username}/close-friend/` | |
| GET | `me/follow-requests/` | incoming requests |
| POST | `me/follow-requests/{username}/accept/` | |
| POST | `me/follow-requests/{username}/reject/` | |
| DELETE | `me/followers/{username}/` | remove a follower |
| GET | `me/blocked/` · `me/muted/` · `me/close-friends/` | |

## Posts & feed — `apps/posts`
| Method | Path | Notes |
|---|---|---|
| POST | `media/` | multipart `file, alt_text?` → media id (step 1) |
| DELETE | `media/{id}/` | discard an unattached upload |
| POST | `posts/` | `caption, media_ids[], visibility, comments_enabled, allow_downloads, location_name` (step 2) |
| GET / PATCH / DELETE | `posts/{id}/` | PATCH/DELETE author only; PATCH `is_archived` to archive |
| POST | `posts/{id}/repost/` | `caption?`; only public posts of public accounts |
| GET | `feed/` | me + people I follow, newest first; muted & hidden excluded |
| GET | `users/{username}/posts/` | profile grid |
| GET | `me/archive/` | my archived posts |
| GET | `hashtags/{name}/posts/` | |

Visibility: `public` (everyone, or followers if the account is private), `followers`, `close_friends`.

## Interactions — `apps/interactions`
| Method | Path | Notes |
|---|---|---|
| POST / DELETE | `posts/{id}/like/` | idempotent → `{liked, like_count}` |
| GET | `posts/{id}/likes/` | who liked |
| GET / POST | `posts/{id}/comments/` | top-level, oldest first; POST `body, parent_id?` |
| GET | `comments/{id}/replies/` | |
| PATCH / DELETE | `comments/{id}/` | edit: comment author; delete: comment or post author |
| POST / DELETE | `posts/{id}/save/` | bookmark |
| GET | `me/saved/` | most recently saved first |
| POST / DELETE | `posts/{id}/hide/` | "Not interested" |

## Notifications — `apps/notifications`
| Method | Path | Notes |
|---|---|---|
| GET | `notifications/` | verbs: follow, follow_request, follow_accepted, like, comment, reply, repost |
| GET | `notifications/unread-count/` | `{unread}` |
| POST | `notifications/{id}/read/` · `notifications/read-all/` | |

## Moderation — `apps/moderation`
| Method | Path | Notes |
|---|---|---|
| GET / POST | `reports/` | POST `target_type (post/comment/user), target_id (uuid or username), reason, details?` |
