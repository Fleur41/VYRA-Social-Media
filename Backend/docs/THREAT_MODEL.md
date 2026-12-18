# Threat model (backend)

Scope: the Django API, its workers and the services it talks to. The Android app is treated as
untrusted: every rule below is enforced on the server. Companion documents:
[AI_PERMISSIONS.md](AI_PERMISSIONS.md), [MEDIA_PERMISSIONS.md](MEDIA_PERMISSIONS.md),
[PRIVACY.md](PRIVACY.md) (the privacy checklist) and [OPERATIONS.md](OPERATIONS.md) (secrets, backups,
incidents). Reviewed 2026-12-04; review again before launch and after any new feature that handles
private data.

## What we protect
1. **Accounts:** passwords, sessions, email addresses, birth dates.
2. **Private content:** private-account and close-friends posts, stories, direct messages and
   attachments, AURI conversations, your-activity data.
3. **Safety data:** blocks, mutes, restricts, hidden-story lists, reports and who filed them.
4. **Integrity:** counters, rankings, mission points, moderation decisions.
5. **Availability and money:** AI, storage, push and bandwidth spend.

## Who might attack
| Actor | Wants to |
|---|---|
| Curious or hostile user | see private content, find out who blocked or reported them, harass someone |
| Spammer or scammer | mass-follow, mass-message, post scam listings, farm points |
| Account thief | take over an account (credential stuffing, stolen phone, phished email) |
| Abusive former partner or stalker | track someone's location or activity |
| Prompt injector | make AURI act or leak data through text placed in posts |
| Malicious uploader | ship malware, oversized files or metadata through media |
| Rogue or careless staff | read data they don't need, or make unreviewable decisions |
| Infrastructure attacker | steal secrets, the database or backups; exploit a dependency |

## Trust boundaries
```
 Android app ──HTTPS + JWT──► API (Django) ──► PostgreSQL, Redis
     ▲                         │   │
     │ push (FCM)              │   └──► Celery workers ──► FCM, SMTP, AI and translation providers
     └─────────────────────────┘
 Browser ──HTTPS──► /account/delete/, /account/verify-email/ (CSRF, strict CSP), /admin/ (staff)
 App ──signed URL──► object storage (private bucket)      App ──WebRTC──► peers / TURN / LiveKit
```

## Threats and mitigations

| # | Threat | Mitigation in place | Where |
|---|---|---|---|
| **Accounts and sessions** ||||
| A1 | Credential stuffing, password guessing | login 10/min and register 5/min throttles; failed logins logged per account; Django password validators; passwords hashed with Django's PBKDF2 | `accounts`, settings `THROTTLE_*` |
| A2 | Stolen token or phone | 15-min access tokens; refresh rotation with blacklist; per-device sessions that can be signed out (refresh dies at once, access within its lifetime); logout everywhere; password change and reset revoke every session | `accounts/sessions.py`, `authentication.py`, ADR-038 |
| A2c | Google or Apple sign-in used to take over an account | ID tokens verified server-side (signature, issuer, audience, expiry, nonce); identities keyed on the provider's `sub`; an existing email is never linked automatically, only by the signed-in owner; the last sign-in method can't be unlinked | `social_login`, ADR-043 |
| A2b | Stolen staff or moderator password | two-factor authentication required for the admin and staff API endpoints; codes single-use and rate-limited; secrets encrypted; optional network allowlist for the admin | `twofactor`, ADR-042 |
| A2c | Forged client IP (`X-Forwarded-For`) to dodge per-IP limits or the admin allowlist | the header is trusted only for `TRUSTED_PROXY_COUNT` proxies | `common/net.py` |
| A3 | Account discovery through reset | reset always returns 202; login errors don't say which part was wrong | `accounts/views.py` |
| A4 | Email takeover of the reset channel | email verification with signed links bound to the address; changing it needs the password and a confirmation from the new address, the old one is warned first, and a new password cancels it | `accounts/verification.py`, `accounts/email_change.py`, ADR-049 |
| A5 | Suspended person evades | suspension bumps the session version and blocks login; content hidden | `moderation` |
| **Authorization and privacy** ||||
| B1 | Reading private posts, stories, chats by id | every query goes through visibility selectors; hidden objects return 404, not 403; an automated test hits every route anonymously | `*/selectors.py`, `common/tests/test_access_control.py` |
| B2 | Learning you were blocked, restricted, hidden from or reported | blocked profiles look like missing accounts; restrict and story hiding are silent; reporters are never shown to anyone, including the moderation queue | `social_graph`, `moderation` |
| B3 | Location tracking | no GPS stored; places are free text; photo EXIF/GPS stripped; every video transcoded with all metadata dropped before others can see it, and the original deleted | `common/validators.py`, `posts/video.py` (ADR-041) |
| B4 | Leaks through notifications and logs | pushes carry ids and names, never post, comment, chat or listing text; logs and Sentry scrub tokens and query strings; AURI logs token counts, not prompts | `notifications/push`, `common/observability.py` |
| B5 | Over-broad data in exports | exports leave out other people's messages, internal moderation notes, reporters and push tokens; password re-entry and a short-lived signed link | `data_export` |
| B6 | Minors exposed to adults | age gate at sign-up (13+), teen accounts start private and only get messages from people they follow; live 16+, AURI 18+ | `accounts/age.py` |
| **Abuse** ||||
| C1 | Spam (follows, comments, messages) | per-action throttles; message requests limited until accepted; automatic checks on everything people write (repeats, links, mentions, new-account links, blocked terms) with repeat offenders reported to moderators; reports and blocks | settings `DEFAULT_THROTTLE_RATES`, `messaging`, `antispam`, ADR-045 |
| C2 | Scam listings | keyword screening holds suspicious listings for review; reports; organizers named | `opportunities/safety.py` |
| C3 | Points farming | points paid once per person per mission; automatic steps confirmed by real activity, never self-reported | `missions`, ADR-039 |
| C4 | Harassment through replies, tags, mentions | restrict, block, mention and tag settings, tag review, story hiding, reply switches | `social_graph`, `tagging`, `stories` |
| C5 | Moderator abuse | separate permission for the queue; appeals reviewed by a different moderator; every action recorded; community moderators act only below their own role | `moderation`, `communities` |
| **AI** ||||
| D1 | Prompt injection through posts | retrieved content wrapped as untrusted; tool allowlist with schema validation; tools only read what the user can see | `auri/tools.py` |
| D2 | AI acting without consent | AURI only drafts; every change needs confirmation and runs through normal permission checks; drafts expire after 1 hour | `auri/actions.py` |
| D3 | AI cost blow-up | per-user request and token caps, optional global cap, output token cap, tool-round cap, timeout | `auri/quotas.py` |
| D4 | Private data sent to the AI provider | only username, display name, language and (with consent) interests; never DMs or media | `auri/prompts.py` |
| **Media** ||||
| E1 | Oversized or fake files | size caps; images must decode in Pillow; videos probed with ffprobe and re-encoded, so only a clean MP4 is ever served | `common/validators.py`, `posts/video.py` |
| E2 | Hotlinking private media | private bucket, signed URLs that expire in 1 hour, issued after the visibility check | settings `STORAGES` |
| E3 | Downloading what the creator didn't allow | downloads only with creator permission, re-checked when the link is used; licensed audio never exportable | `downloads` |
| **Infrastructure** ||||
| F1 | Secret leakage | secrets only from the environment; `.env` never committed; production deploy checks fail on fake providers, a JWT key equal to the Django key, `.local` email addresses and per-process caches; rotation runbook | `common/checks.py`, OPERATIONS.md |
| F2 | Transport attacks | HTTPS redirect, HSTS, secure cookies, nosniff, `X-Frame-Options: DENY`; CORS closed by default | `config/settings/prod.py` |
| F3 | Web forms (deletion, email confirm) | CSRF, strict CSP with nonces, rate limits per IP and per login, no JavaScript | `accounts/web.py` |
| F4 | Vulnerable dependencies | `pip-audit` and `bandit` in CI; pinned requirements | `.github/workflows/backend.yml` |
| F5 | Data loss | encrypted, versioned backups with a restore drill | `scripts/`, OPERATIONS.md |
| F6 | Abuse of the API schema | Swagger and the schema are staff-only in production | `config/settings/prod.py` |

## Open risks (ranked)
1. **No malware scanning** of uploads (needs a provider). Files are never executed and are served
   from the bucket, not the API host.
2. **No automatic content classifiers** (nudity, hate). Spam has rule-based checks (ADR-045); for
   everything else reports, throttles and the listing heuristic are the only signals, and moderation
   load grows with users.
3. **Messages aren't end-to-end encrypted.** They're protected in transit and access-controlled on
   the server; staff with database access could read them. State this honestly in the privacy policy.
4. **Self-declared age.** No verification; accounts from before age collection count as adults until
   they add a birth date.
5. **Providers not yet exercised for real** (AURI, Google Translate, push delivery to a phone): the integrations are
   tested against fakes only. LiveKit, LibreTranslate and coturn have run for real on a local
   server.
6. **TURN relay into the private network.** Any signed-in user can use the relay. The production
   config blocks private ranges; it must be used, on a server of its own (`deploy/coturn/`).

## How to keep this current
Add a row when a feature handles private data or calls an outside service, and re-run the review
before each public release. A feature isn't done until its threats are listed here.
