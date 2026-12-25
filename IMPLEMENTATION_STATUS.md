# VYRA: implementation status

_Last updated: 2026-12-04 (Phase 7 backend)_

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

### ✅ Phase 7: production hardening (backend)
- Account deletion repairs counters on other people's content and hands community ownership to the next most senior member
- Data export ("Download your data"): password-confirmed, built in the background, signed short-lived link, deleted after 7 days; leaves out other people's messages, internal notes and push tokens
- Age safeguards: date of birth at sign-up (13+), teens private by default and messageable only by people they follow, live 16+, AURI 18+, all configurable
- Observability: optional Sentry with personal data off, Prometheus metrics by route name behind a token, Redis in readiness, JSON logs
- Security: VYRA deploy checks plus a `check --deploy` test on production settings, an anonymous-access test over every route, API docs staff-only in production, bandit in CI, `requests` upgraded for a known vulnerability
- Performance: N+1 tests on 11 list endpoints (fixed the conversations list: 3 queries per chat → constant), a Locust scenario and a `seed_loadtest` command
- Backups: `pg_dump` backup, checksum-verified restore and a restore drill, tested in Docker
- Admin static files served by WhiteNoise in production
- Docs: deployment plan, operations runbook, Play data-safety checklist, ADRs 025–030
- 269 tests passing on PostgreSQL 17 and on SQLite; verified end to end in Docker (worker-built export, age rules, deletion)

### ✅ Web account deletion
- `/account/delete/`: a public page for Google Play's deletion link that explains what's deleted and kept, then deletes with login, password and confirmation (no JavaScript, strict CSP, CSRF, rate limits)

### 🚧 Phase 8: backend completion
- ✅ Search: typo-tolerant search (PostgreSQL trigram) across people, hashtags, communities and posts, with top results and paginated lists
- ✅ Explore: For You, Trending, popular reels, staff-curated topic tabs and trending hashtag tiles, with explainable ranking (engagement, recency, interests, diversity) and a reason on every item
- ✅ AURI `trending_topics` tool
- ✅ Mentions and tagging: linked @mentions in captions and comments, people tags on photos (with positions), consent settings, tag review, remove yourself, Tagged tab, @ autocomplete, notifications that respect `notify_mentions`, data export
- ✅ Feed ranking: ranked Home (with a Latest option) and Reels, each post with a reason; affinity from your own activity only with personalization on; reset recommendations; recommendations summary; "Why am I seeing this?" built from the same signals
- ✅ Story highlights (with an opt-in story archive and immediate clean-up of orphaned stories) and "Liked by" previews on posts
- ✅ View and share counts: batched view reporting, shares from chats and the share sheet, author insights, already-seen posts ranked lower, 90-day view retention
- ✅ Your activity (likes, comments, recently viewed, Not interested, with bulk removal; time spent with daily limit and break reminder settings) and Restrict (hidden comments with approval, chats to requests, hidden read receipts, no mentions or tags)
- ✅ Trust: email verification (signed links, app and web), reporting direct messages, versioned Terms/Privacy acceptance (required at sign-up, re-asked on new versions), report a problem with screenshots, and a device list with per-device sign-out
- ✅ Notifications for story reactions, community join requests and approvals, comments on community posts, going live, interest in listings and completed missions, each with a setting; mission points credited once per mission with `me/points/`
- ✅ Stories: replies arrive as direct messages linked to the story, hide your story from specific people (stories and highlights), report a story (kept as evidence until decided, removable by moderators), and un-reacting withdraws the notification
- ✅ Docs: threat model, AI and media permission matrices, roadmap and cost control, an architecture diagram in the root README, an extended Play submission checklist; refreshed backend README and architecture overview
- ✅ Product analytics: anonymous daily totals (active users by platform, sign-ups, posts, messages, AURI requests and tokens, reports and more) from a nightly roll-up and live counters; no per-person events; staff-only API and admin with two-factor
- ✅ Product decisions (ADR-046): no crossposting at launch, the AURI crown is the brand mark (no premium tier), messages from deleted accounts keep their text
- ⏭ Next: the pre-launch backend items in `Backend/docs/ROADMAP.md` (real providers in staging); the Android app starts on the product owner's go-ahead
- ✅ Video transcoding: every post, reel, story and message video becomes an H.264 MP4 without metadata (the original is deleted) before others can see it; 720p and 480p versions for posts and reels
- ✅ Two-factor authentication: authenticator-app codes with recovery codes, two-step sign-in, required for staff and moderators in the admin and the moderation API; admin network allowlist; client IPs no longer forgeable through `X-Forwarded-For`
- ✅ Changing the email address: password first, confirmed from the new address, the old one told, cancelled by a new password (ADR-049)
- ✅ Sign in with Google and Apple: server-verified ID tokens, VYRA's own tokens and two-factor as usual, no automatic linking to an existing email, link and unlink in settings, set a first password
- ✅ AURI: drafts to join a community, respond to an opportunity and share a post; community and opportunity search tools; alt-text suggestions from your own photos
- ✅ Automatic anti-spam checks on everything people write (repeats, links, mentions, new-account links, staff-managed blocked terms), with repeat offenders reported to moderators
- 463 tests passing on PostgreSQL 17 (462 on SQLite, which skips the pg_trgm typo-tolerance test)

### Known limitations
- Videos are progressive MP4 (1080p main file plus 720p and 480p for posts and reels), not HLS yet; HLS comes with a CDN. Documents sent in chats keep their own metadata.
- Translation needs a provider configured (`TRANSLATION_PROVIDER`). The default is `disabled`, which returns an honest 503.
- Visual search uses perceptual hashing, which finds near-duplicates and similar compositions, not semantic matches. Embeddings are planned.
- Push needs a Firebase project and service account (`PUSH_PROVIDER=fcm`). Real pushes reached a browser (2026-12-07) and the Android app on an emulator (2026-12-10) through Firebase; a real phone is untested. Email verification links need an App Link domain (or the web page) in production, and nothing is gated on verification yet.
- Age is self-declared (no verification). Accounts from before age collection are treated as adults until they add a birth date.
- Calls need a TURN server (coturn) in production. Real calls ran through a local one (2026-12-07, and between two Android emulators on 2026-12-14), and a hardened production config is in `Backend/deploy/coturn/`; real phones and mobile networks are untested. Group calls use a mesh of up to 8 people; there's no SFU or live streaming yet.
- AURI needs `AURI_PROVIDER=anthropic` and `ANTHROPIC_API_KEY`. The real provider is tested against a mocked SDK client; a live call hasn't been run yet. AURI image understanding is limited to alt-text suggestions.
- Live needs a LiveKit server (`LIVE_PROVIDER=livekit`, `LIVEKIT_*`). A real stream ran on a local LiveKit server (2026-12-07); phones and internet connections are untested. The LiveKit webhook only re-checks people as they connect; Django still ends lives on host action or timeout. Lives aren't recorded.
- Communities don't notify members about every new post (by design, to avoid noise), and community posts are text plus a link (no media).
- The opportunity scam check is a keyword heuristic, not a classifier; user reports remain the main signal.
- Moderation has no automatic content classifiers (images, text toxicity). Spam checks are rules, not a classifier.
- Translation works with a real, self-hosted LibreTranslate server, but short Swahili and Hindi text is often mistranslated (ADR-010). Google Translate is tested only against a mocked HTTP client.
- Sign in with Google worked with a real Google account on a web page (2026-12-07) and in the Android app on an emulator (sign-up 2026-12-08, signing back in 2026-12-18). Sign in with Apple is tested only with locally signed tokens. Production needs its own client ids.
- Messages aren't end-to-end encrypted. Voice-note duration is reported by the client, not probed on the server.
- `POST_SHARE_URL` defaults to a `vyra://` deep link; production needs an https App Link domain so shared links open for people outside the app.

### ⏭ Next
- Before launch: the checklist in `Backend/docs/DEPLOYMENT.md` (infrastructure, providers, legal copy, the web deletion page, a staging load test)
- Roadmap, cost controls and the remaining backend work: `Backend/docs/ROADMAP.md`; open security risks: `Backend/docs/THREAT_MODEL.md`
- Android app (`Mobile/`): steps 1 to 7 done (accounts; feed, posts, comments and following; profile editing, reporting and blocking; stories and reels; chat; notifications and pushes; AURI and missions), and step 8 (communities, opportunities, settings and live)

## Android: `Mobile/`
Started 2026-12-07. Setup, modules and decisions: `Mobile/README.md`.

### ✅ Step 1: foundation and accounts
- Gradle project with shared build rules, dev/staging/prod builds, dark and light themes from the design, English and Swahili
- Networking with token refresh, tokens encrypted with the Android Keystore, Room cache of the person's own profile
- Sign-up, sign-in, two-factor codes, Continue with Google, password reset and email confirmation (both open from the email link)
- Six tabs, own profile (works offline), theme choice, log out with Yes/No
- Checked on an emulator (Android 17) against the local backend: sign-up with the server's errors, sign-in, log out, reset and confirm links, token refresh after 15 minutes, sign-out from another device, offline profile, Swahili and large text

### ✅ Step 2: feed, posts and people (2026-12-08)
- Home feed with paging, pull to refresh and an offline copy; likes and saves show at once and go back if the server refuses
- New posts with text and up to 10 photos, descriptions for each photo, audience and a comments switch; delete your own, "Not interested" for others
- Post screen with comments, replies and links to mentioned people
- People search, profiles with a post grid, follow, unfollow and requests to private accounts, followers and following, answering follow requests
- Checked on an emulator (Android 17) against the local backend, including offline, a private account, Swahili with large text, upgrading from step 1 and the shrunk build

### ✅ Step 3: profile editing and safety (2026-12-08)
- Edit name, username, bio, website, location, photo and the private account switch
- Report a post, comment or account, then optionally block; block and unblock from a profile; blocked accounts in Settings. A blocked person's posts leave the phone at once
- Checked on an emulator (Android 17) against the local backend, including upgrading from step 2 and Swahili with large text

### ✅ Step 4: stories and reels (2026-12-08)
- Story circles on Home and a full-screen viewer: photos and videos, hold to pause, reactions, report; viewers and delete for your own
- Reels tab with swiping, sound on/off, like, save, comments and follow; views are counted
- New story (photo or video) and new reel, with audience and length checks; videos play in posts too
- Logging out now also removes cached photos and videos from the phone
- Backend: reels say whether you follow the author, stories say how you reacted. Fixed: a reel or post created while its video was still being processed could lose the video, and a reel could get past its length limit
- Checked on an emulator (Android 17) against the local backend, including offline, the light theme, Swahili with large text, animations turned off, upgrading from step 3 and the shrunk build. Sharing a video story from the app and TalkBack weren't tried

### ✅ Step 5: chat (2026-12-08)
- Chat tab with unread counts, search, and message requests to accept, delete or block
- Conversations with text, photos, videos, quoted messages, reactions, shared posts, story replies, "typing" and "Seen"; copy, unsend, delete for me and report; mute, delete, leave and block
- Messages show at once and arrive live. One that couldn't be sent stays with "Try again", and is never sent twice
- New chats and groups; a Message button on profiles; sending a post or reel to people; replying to a story
- Backend: the live connection accepts its token in a header, and group changes arrive live. Fixed: with Redis, every quiet live connection was cut after 5 seconds, and sharing a post in a chat answered with an error although it was sent
- Checked on an emulator (Android 17) against the local backend with several accounts, including offline, the light theme, Swahili with large text, switching accounts and the shrunk build. TalkBack and slow networks weren't tried

### ✅ Step 6: notifications and pushes (2026-12-10)
- A bell on Home with a count of what's new, and a list of follows, likes, comments, mentions, tags and the rest; tapping one opens the post, profile, follow requests or chat
- Pushes through Firebase, in the app's own language: messages (with requests), activity and everything else each have their own Android channel. A newer message replaces the older notification from the same chat, and nothing shows while the app is open or after signing out
- Asks for permission once, from the notifications list rather than at the first start; Settings links to the phone's notification settings
- Backend: pushes to Android carry only data (ADR-048), with the names the app needs to write the text itself. The Firebase key can be mounted into Docker from outside the project (`FCM_KEY_FILE`)
- Checked on an emulator (Android 17) with a real Firebase project: follows, message requests and messages arrived with the app in the background, nothing showed while it was open, and tapping opened the right profile or chat. Found and fixed: opening the list didn't clear the count when the newest notification was already read. A real phone, Doze and TalkBack weren't tried

### ✅ Step 7: AURI and missions (2026-12-10)
- The AURI tab from the design: a greeting, suggestions to start from, and the current mission. Replies stream in word by word, with Stop, writing the latest reply again, helpful or not, and reporting a reply to VYRA's team
- Drafts from AURI (post, message, follow, mission, community, opportunity, sharing a post) show as cards: the text can be edited, and nothing happens until Confirm. Once done, Open goes to the post, chat, profile or mission
- Always visible whether the replies come from a real AI or the demo, and how many requests are left today. "What AURI knows about you" shows exactly what it's told and what it never sees
- Earlier conversations to carry on with or delete, deleting all of them, and AURI's settings: on or off, keeping conversations, personalization
- Missions: suggested and all missions, starting one, its steps with "Mark as done" for those VYRA can't see, resources, a daily reminder, pause, resume and stop, and points. A notification about a finished mission opens them
- Backend: drafts about a mission, community or listing also carry its name, so the app can say what is being confirmed
- Checked on an emulator (Android 17) against the local backend's demo AURI: streaming, follow and post drafts (edited, then confirmed and opened), a failed reply, feedback and a report reaching the moderation queue, conversations, turning AURI off and on, and a mission from start to pause and resume; the first screen also in Swahili. Found and fixed: the server refused the stream (406) because the app asked only for `text/event-stream`. A real AI, Stop on the emulator (the demo replies too fast), the light theme, TalkBack and the shrunk build weren't tried

### ✅ Step 8, part 1: communities (2026-12-10)
- Communities, from a new entry in Search: discover and search them, the ones you joined, and start one (public or private)
- A community's page: what it's about, topics, rules, members, Join or Ask to join (withdraw a request, leave), pinned posts first, then posts with an optional link, and comments. Members write; others are asked to join
- Moderators approve or decline requests to join a private community, pin and unpin posts, and remove posts and comments with a reason that goes in the community's mod log. Authors delete their own posts and comments
- Reporting a community, a post in one or a comment, and blocking the author afterwards
- Notifications open the right place: an approved request opens the community, a request to join opens the requests, a comment opens the post. AURI's "join a community" drafts open the community once done
- Backend: pushes about a community also carry its address (`community_slug`), since the app opens communities by address
- Checked on an emulator (Android 17) against the local backend with two accounts: discovering, joining a public community, asking to join a private one and being approved (the notification opened it), posting, commenting, creating a private community, approving a request, pinning, removing with a reason (in the mod log) and reporting a post. Found and fixed: counts didn't update after coming back from a post; the "New post" button and community letters were unlabelled or read out for TalkBack. Once, Home showed blank after the app went back to its first screen by itself; it didn't happen again

### ✅ Step 8, part 2: opportunities (2026-12-10)
- Opportunities, from a new entry in Search: open listings with search and a filter by kind (collaboration, project, learning, event, creator partnership, volunteering; no jobs), the ones you saved, and your own in every state
- A listing: when (in its own time zone, named when it isn't the phone's), the deadline, where, paid or not, accessibility notes, the link's real domain before opening it, who posted it (verified, on VYRA since when, in which community) and VYRA's safety notice
- Save, with a reminder before it starts or closes; "I'm interested" with a note only the organizer reads, and taking it back; reporting a listing
- New listings: kind, title, description, remote, in person or hybrid (a city, never an address), start date and time, deadline, paid, link (https only) and accessibility notes, checked before sending. Times are set in the organizer's time zone. One that looks like a scam says it's waiting for review
- Organizers see who is interested and their notes, and close, reopen or delete a listing. "Interested in your listing" notifications open it, and so do AURI's drafts once confirmed
- Checked on an emulator (Android 17) against the local backend with two accounts: filtering, saving with a reminder, answering with a note, creating a learning event with the date and time pickers (stored in the right time zone), seeing the answer, closing and reopening, the notification, and a scam-like listing held for review. Found and fixed: "Posted Just now" read wrongly

### ✅ Step 8, part 3: settings (2026-12-10)
- Where you're signed in: each device with its name, app version, address and when it was last active, this one first; sign out one device or every device
- Password: change it (other devices are signed out, this one keeps going on new tokens), or set a first one for accounts made with Google
- Email: see whether it's confirmed and get a link to confirm it, or change it with the password; the new address takes over once its link is confirmed, and the change can be resent or cancelled until then (2026-12-18, emulator-checked). Accounts made with Google set a password first
- Privacy: private account (with a question before going public), who can mention or tag you, message requests and read receipts
- Tag review: a switch to hold new tags until they're approved, and a list to approve or remove them (removing is final for that post), also opened by the "wants to tag you" notification (2026-12-18, emulator-checked)
- Post archive: "Archive" in the menu of your own posts and reels takes one off the profile and every feed without deleting it; Settings > Archive lists them, and "Show on profile" puts one back in its place (2026-12-18, emulator-checked with posts; not yet from a reel's long-press sheet)
- Saved posts: Settings > Saved lists the posts and reels saved with the bookmark button, the last saved first; saving or unsaving an open post updates the list behind it (2026-12-18, emulator-checked)
- Your activity: Settings > Your activity has tabs for likes, comments, watched reels and posts marked Not interested. Select several to unlike, delete or show again; Watched clears as a whole. Comments show whose post they are on and its picture (`me/activity/comments/` now sends both) (2026-12-18, emulator-checked). Since 2026-12-20 Watched has posts too: a post counts once at least half of it was on screen for a second, a reel once it has played for a second, and authors' insights get where it was seen (Home, a profile, Explore, search, a hashtag, sent in a chat). Posts you've seen now rank lower in Home for a week, as the server intends
- Suspended accounts and appeals: signing in to a suspended account opens a page with the reason, the moderator's note, until when, and one appeal, then how the appeal stands. Settings > Account status lists every decision about the person's account or content (warnings, removed content, suspensions, ended lives), each with one appeal; the push about a decision is in the app's language and opens it. Server: a sign-in refused for a suspension carries a 30-minute token for the two suspension endpoints, so people who sign in with Google and have no password can appeal too (2026-12-22, emulator-checked in Swahili with a password; the Google path only by server tests, and the push only by unit tests)
- Close friends and hiding your story: Settings > Close friends and Settings > Hide story from choose who's in each list, from your followers or by searching; someone taken off stays on the page until you leave, to undo it. Both are also in a profile's ⋮ menu. Before, a story or post could be shared with close friends but nobody could be made one in the app. Server: `relationship.is_story_hidden` on profiles, only for the person who hid it (2026-12-22, emulator-checked in Swahili)
- Mute: in a profile's ⋮ menu, with Settings > Muted accounts to take it back. Their posts leave Home, Reels, Explore and searches on the phone at once, and their stories leave the circles. Fixed on the server: after unmuting, Explore kept an older list without them for a while (2026-12-20)
- Restrict: in a profile's ⋮ menu and a chat's details, with Settings > Restricted accounts to take it back. Their new comments on your posts show as "From someone you restricted" with See comment, then Approve or Delete; the chat moves to requests at once. Found and fixed on the server: hidden replies weren't counted for anyone, so the post's author couldn't find them and the person who wrote one could tell (2026-12-20)
- Post insights: "View insights" on your own posts (and in a reel's long-press sheet) opens views, likes, comments, reposts, saves and shares, where people saw it, how many of them follow you, and how it was shared. Who they are is never shown (2026-12-20, emulator-checked in English and Swahili; not yet from a reel's long-press sheet)
- Time spent: Settings > Time spent shows the last seven days and the daily average, with a daily limit and a break reminder. The phone counts only while VYRA is on screen, keeps to the limits offline too, and waits for a call or live to end before saying anything; the limit is mentioned once a day and nothing is locked. `me/activity/time/` now answers for the phone's own date, so the days are right in every time zone (2026-12-20, emulator-checked in English and Swahili, both reminders included; waiting during a call or live not yet)
- Photo and video descriptions in Edit post: the ALT badge on each opens the description, written by hand or, for photos, by AURI; they're saved with the rest (2026-12-18, emulator-checked except asking AURI). AURI failing now shows in the description sheet, not behind it, on New post too
- Tagging people in reels: "Tag people" on New reel (in the whole reel, as a video has no still place for a name), "With amina and 2 others" in the reel viewer, opening the list with Remove me (2026-12-18, emulator-checked). Found and fixed: while a video was processing the server counted it as hidden, so tags in it were refused and @mentions in a new reel's caption were dropped; now both are kept and people are told once the video is ready. Errors when sharing a reel show above Share
- Edit post: "Edit post" in the ⋮ menu of your own posts ("Edit reel" in a reel's long-press sheet) changes the caption, tagged people, location, audience, comments and downloads; only what changed is sent, and people who haven't approved their tag yet stay tagged (2026-12-18, emulator-checked). The server now refuses an edit that leaves a post with no caption and no media
- Tagging people: tap a photo while making a post to put someone's name there, or tag them in the whole post; names show on a tap, a list shows everyone tagged, and anyone can take themselves off (2026-12-18, emulator-checked). Found and fixed: errors when sharing a post showed at the end of the form, off screen; now above Share
- Interests: change what was picked after signing up, and turn suggestions on or off
- Language: the app in English, Kiswahili or the phone's language (kept by Android 13 and later, by the app before that), and the language Translate uses
- Two-factor authentication: turn it on with an authenticator app (opened from the page, or the key copied), recovery codes to copy or save as a file, new codes, and turn it off with the password and a code. Accounts made with Google set a password first
- Download your data: ask with your password, see it being prepared, then download the ZIP straight to Downloads (a browser on Android 9 and older). The "ready" notification opens this screen
- Delete account, with what's deleted and what's kept in the same words as the web deletion page, a link to download your data first, the password, and a last confirmation. Accounts made with Google set a password first
- Terms and policies, and a prompt that can't be dismissed when new versions need accepting
- Report a problem, with the kind, what happened, the app version and phone; your reports, with VYRA's replies
- Settings now matches the paths the web deletion page gives (Settings → Account → Delete account, Download your data)
- Checked on an emulator (Android 17) against the local backend: new terms (Back can't dismiss it, accepting is stored), devices and signing one out, a wrong then a right current password, a report and its reply, the data export from request to the ZIP in Downloads and from its notification, signing out everywhere and deleting a throwaway account. Found and fixed: the deletion text said messages are deleted (they stay in the other person's chat, as decided in ADR-046), and downloading went through Chrome, which stops at its first-run screen on a new phone

### ✅ Step 8, part 4: live (2026-12-10)
- Live, from a new entry in Search: lives on air now and coming up, refreshed on coming back, and a "Go live" form (title, everyone or followers, chat on or off)
- One screen for hosts and viewers: the video fills it (LiveKit's Android SDK 2.32.0, free and open source), with the host, a LIVE badge, how many are watching (checked every 15 seconds), the server's note that lives aren't recorded, and the chat over the video
- Hosts: going on air only after allowing the camera and microphone, microphone on and off, front and back camera, chat on and off, who's watching (with removing someone), and ending, which Back asks about first. Backing out before going on air cancels the live
- Viewers: watching without publishing, chatting, deleting their own messages, reporting the live or a message. Being removed, the live ending, the video stopping and reconnecting each show what happened
- "@x is live now" notifications open the live
- Checked on two emulators (Android 17) against a local LiveKit server with two accounts: going live with the emulated camera, watching from the notification, chat both ways, chat off and on, microphone and camera switch, leaving and the count dropping, removing a viewer, ending (host and viewer), backing out before going on air, and reporting a live. Found and fixed: the live list didn't refresh on coming back, and the end screen showed how many were still watching (usually 0) instead of the most at once
- The app is larger: WebRTC's native libraries add about 14 MB on a typical phone (Play delivers only that phone's), and the all-in-one APK went from 4.4 to 59 MB
- The local test ran with the `.env` lines in docs/OPERATIONS.md; they were taken out again afterwards, so live is off locally until they're added back

### ✅ Step 9: hardening (2026-12-10)
- Offline: a bar says so while the phone has no network. Failed loads try again by themselves when it's back, also on screens left in the meantime, and chat reconnects at once instead of waiting out its backoff
- Checked on the emulator with the network off and on: every screen keeps what it had (the Home feed and the profile from the phone) and says the server can't be reached, likes that fail are undone, and Devices, Chat, Reels and AURI reloaded by themselves when the network came back
- LeakCanary 2.14 in debug builds only, also watching closed screens and cleared view models. Two walks through about 20 screens, and going live three times, found no leaks. Its Compose inspector crashes on this Compose version, so it's left out
- Accessibility: a scan of every reachable screen for unnamed controls and touch targets under 48 dp found the chat switch on "Go live" without a name; it's now a labelled row like the others. At 200% text, "Followers" and "Following" both read "Follow…" and tab labels were cut off; they now shrink to fit
- Play: release builds sign with the upload key when given its details from outside the repo, and the version code can be set per build. LiveKit's screen-sharing service and permissions are removed, so Play needs no foreground-service declaration. A bundle signed with a throwaway key verified, and going live still works. Steps in `Mobile/README.md`; the Android half of the data safety answers in `Backend/docs/PLAY_DATA_SAFETY.md`
- Not done: uploading to Play internal testing needs a developer account (a one-time US$25 fee) and an upload key, both the owner's

### ✅ Onboarding (2026-12-10)
- Shown once to each account that hasn't done it (`onboarding_completed` in `me/settings/`), before Home. The phone remembers which accounts are done, so the server is asked only until then, and being offline never keeps anyone out
- Interests: hashtags in use now plus 18 common topics (shown in the app's language, saved in English), up to 30. A separate switch turns on suggestions (personalization), off unless the person turns it on, saying what's used and that messages and AURI chats never are. Picking interests without it says they won't change anything yet
- People to follow: the authors of trending posts, with follow and take-back (requests for private accounts). With none, it points to Search
- Skipping saves only that it's done, so nothing set before is cleared. If saving fails, "Not now" lets the person in and onboarding shows again next time
- Checked on the emulator with two accounts: choices and the follow reached the server, a restart went straight to Home, a second account on the same phone got its own onboarding, and a failed save offline came back on the next launch

### ✅ Chat: voice notes, files and groups (2026-12-14)
- Voice notes: tap the microphone to record (asked for only then), then send or delete. Up to 5 minutes, AAC in an M4A file as the server accepts; under a second is too short and isn't sent. Recording stops when the app goes to the background and waits to be sent. The recording is deleted once the server has it, or when it's thrown away; any left over go when signing out
- Playing: one voice note at a time, with play and pause, progress and length. It streams through the signed-in download and is never kept in the video cache
- Files: PDF, text, Word, Excel, PowerPoint and ZIP, up to 25 MB, checked on the phone before uploading. Tapping one downloads it to the app's cache and offers apps that open it; such files are deleted after an hour (with the next download) and when signing out, and other apps only see that folder
- Groups: group info from the chat's name or menu shows everyone and who the admins are. Admins rename the group, add people (those already in it aren't offered, up to 64) and remove them after a question. Anyone can leave from there, which goes back to the chat list
- Checked on the emulator against the local server: a voice note from someone else played, a 14-second recording reached the server as a voice note and was deleted from the phone, a too-short one and a deleted one never reached it, a PDF opened in the phone's PDF viewer, a PDF picked from Downloads arrived with its name, and renaming, adding, removing and leaving all worked, with VYRA's notes about them in the chat


### ✅ Stories: rings on profiles and highlights (2026-12-14)
- Profile photos have a story ring: coloured while there's a story you haven't seen, grey once you have, none without stories. Tapping it plays only that person's stories. Like posts, rings and highlights show only to those allowed to see the profile, and not when blocked
- Highlights show as circles under the profile header, with the first story as the cover (videos show the name's first letter). They play from the start, aren't counted as seen and have no reactions, replies or viewers
- Your own: "New" opens an editor with your stories from the last day and your story archive, picked in order and named (up to 30 characters, 100 stories); a long press edits or deletes one. Deleting warns that expired stories in it go too unless they're in another highlight or the archive is on, which the editor can switch. From the story viewer, a story can be added to a highlight (or a new one) and removed from the one being watched
- Checked on the emulator against the local server: a highlight from an expired and a current story saved in the picked order, played, edited, got a story from the viewer and was deleted (the server then removed the expired story); someone else's ring went from unseen to seen after watching

### ✅ Reels: long-press sheet, downloads, translation, find similar and sharing (2026-12-14)
- A long press on a reel, or its ⋮ button, opens a sheet: save, send to someone, share outside VYRA (Android's share sheet), copy link, not interested and report; on your own reels, delete
- Download video, download sound, translate caption and find similar come from the server's `actions/` answer, which applies the same rules as the actions themselves. What the creator turned off shows greyed out with the reason; what doesn't apply (no caption, no sound, translation switched off on the server) isn't shown. If that answer fails, the rest of the sheet still works and it can be tried again
- Downloads go through Android's download manager into Downloads/VYRA, with its notification, and carry on after the app closes. Android 8 and 9 ask for storage permission first. File names from the server are cleaned before use
- A translated caption replaces the original under the reel, marked as a machine translation; tapping that switches back and forth without asking the server again
- Find similar opens a grid of matching public posts. Shares outside VYRA and copied links are counted by channel. `vyra://posts/{id}` links open the post in the app
- Checked on the emulator against the local server, with LibreTranslate running locally: a reel with downloads off showed both downloads greyed out with the reason; on another, the video and its sound downloaded into Downloads/VYRA, the Swahili caption was translated and switched back, find similar found a photo made from the reel, the share sheet opened with the link, copy link and share were counted, and a `vyra://posts/` link opened the post

### ✅ Reels: sound pages and reusing a sound (2026-12-14)
- Under each reel's caption, its sound; tapping it opens the sound's page: its name, creator, how many reels use it, and those reels. "Use this sound" opens a new reel with it, unless the creator doesn't allow that. The creator can switch on that page whether others may use the sound and download it
- New reels can be made with a chosen sound (shown on the form, and removable to keep the video's own). The form also gained "Let others download it" (off by default, as on the server) and, for the video's own sound, "Let others use its sound"
- Server: a reel that reuses a sound now gets it. Before, the sound was only credited and the video kept its own. Once the video is processed, the worker swaps the sound in, cut or padded to the video's length, without re-encoding the picture, in the main file and the smaller versions
- Checked on the emulator against the local server: a silent 5-second video made with Dan's sound came out with that sound in both versions and still 5 seconds long; the sound page showed the new reel when opened again
### ✅ Post actions like Instagram (2026-12-14)
- Posts and reels: like, comment, repost and send, each with its count beside it only once it's above 0, and save on the right. New thin, rounded line icons (`VyraIcons`) for comment, repost, send and save
- Repost from the feed: tap to repost (green, count up), tap again to undo. Shown only where reposting is allowed (public posts of public accounts, not your own); the send count shows on your own posts
- Numbers read like Instagram's: exact below 10,000 (1,414), short above (68.5K)
- With a photo or video, the caption sits under the actions like Instagram: bold username, cut at 2 lines with "… more" in feeds (whole on the post's page), then "View all N comments". Text-only posts keep their text on top
- Profiles look like Instagram's: bold username in the top bar (lock and badge beside it), compact Edit profile / Share profile or Follow / Message buttons, and Posts, Reels and Tagged tabs drawn with VYRA's own icons. The grid has 3 columns of 3:4 tiles marked as reel, photo set or video; the Reels tab has 9:16 tiles with view counts. Each tab loads only when opened. Share profile sends a `vyra://users/{username}` link, which the app opens. Backend: `users/{username}/posts/?kind=reel|post`
- Home looks like Instagram's: the VYRA wordmark in the brand gradient, a create button (VYRA's own icon) and a heart for activity with the unread count; the bar slides away while scrolling down and back on the way up. Posts are separated by space instead of lines. The story tray has bigger circles with a gap inside the ring, new stories first, and thin grey rings and dimmed names for stories already seen
- Reels look like Instagram's: double tap to like with a heart that pops up (it never unlikes), a thin progress line along the bottom, the username in bold with a small rounded Follow button, a one-line caption that opens on tap, a sliding sound title, horizontal dots for more, and the sound's square tile (its creator's photo) at the foot of the buttons, opening the sound's page
- Comments open in a sheet that slides up over Home and Reels (dark over reels) instead of leaving for the post's page, as on Instagram: name in bold with the time, Reply under each comment, replies behind "—— View N replies", delete and report on a long press (and as screen-reader actions), a row of quick emoji, your photo by a rounded box ("Add a comment for {username}…") and a Post button. Replying starts the text with @username and opens the keyboard. The post's own page uses the same rows. Comments can be liked: a small heart with its count on the right of each comment (a double tap on the comment likes it too); the heart shows at once and goes back if the server refuses. Backend: `comments/{id}/like/` (idempotent), `like_count` and `viewer_has_liked` on comments, a `comment_like` notification under the likes setting, recounts on account deletion, and comment likes in the data export
- Chats look like Instagram's: a filled search box, a "Messages · Requests" header, the time after each preview ("· 2d") and a dot for unread chats. In a conversation, messages close together from one person join into one group of bubbles with tighter corners where they meet, the sender's photo by the last one and, in groups, the name over the first; the time shows centred after an hour's quiet instead of on every bubble (a screen reader still hears each one); a double tap hearts a message; up to three emoji show large without a bubble; reactions sit under the bubble's edge
- Notifications look like Instagram's: headed New, Today, This week, This month and Earlier; likes, comment likes and reposts of one thing in a section gather into one row ("amina and 2 others liked your post", two overlapping photos), even with other notifications between them; names in bold with a short time after the sentence; the post's picture on the right, or a Follow back / Following / Requested button on follows that answers at once. Backend: each notification carries `post_thumbnail_url` (only while you can still see the post) and, on follows, `follow_state`, in a fixed number of queries per page
- Search opens on Explore, as on Instagram: a mosaic of posts and reels (blocks of five, one tall tile beside four squares, swapping sides; leftovers at the end as squares) under chips for For you, Trending, Reels and the staff-chosen topics, then VYRA's Communities, Live and Opportunities. Tapping the search box shows recent searches (people, tags and words; kept only on the phone, 20 at most, each removable, Clear all, forgotten on signing out); typing shows Top (a few people and tags, then matching posts), Accounts, Tags and Posts. A tag opens its own page of posts. The grid tile is shared with the profile
- Server: `DELETE posts/{id}/repost/` undoes a repost; posts carry `viewer_has_reposted` and `can_repost`

### ✅ Media on S3 and email over SMTP, tried for real (2026-12-14)
- Ran against a local S3-compatible server (SeaweedFS) and a local mail catcher (Mailpit), both optional services in `docker-compose.yml` (`--profile s3`, `--profile mail`; setup in `Backend/docs/OPERATIONS.md`)
- Checked: photo posts, signed links (a changed or unsigned link is refused), post downloads, video transcoding with thumbnail and smaller version, chat files, data exports, and the Android feed showing a photo from the bucket; password-reset and email-confirmation emails sent over SMTP
- Fixed what it found: links were signed with AWS's old signature version, which newer regions such as Cape Town (af-south-1) refuse, so version 4 is now used; downloaded files, chat files and data exports got their storage name instead of their own (`vyra-data.zip`, `notes.pdf`); download links lived an hour instead of the time the API reports; the story viewer downloaded a story again on each view
- New `AWS_S3_PUBLIC_ENDPOINT_URL` for when the server reaches the storage at a private address: links are signed for the public one
- Password-reset emails can link to a new web page, `/account/reset-password/`, since many mail apps don't open `vyra://` links; `check --deploy` warns while either email link isn't a web address (vyra.W004)

### ✅ AURI in the create screens (2026-12-14)
- New post and New reel: "Write a caption" (say what it's about, pick a tone, choose one of three captions; the suggested hashtags are added unless taken off) and "Post ideas" (a topic and 3, 7 or 14 days gives a day-by-day plan; tapping an idea starts the caption with it). Both show only when AURI is on for the person
- Each photo in a new post has "Describe with AURI": the photo is uploaded, AURI suggests a description, marked as AURI's until it's changed
- A photo's description can now change after uploading (`PATCH media/{id}/`), so editing it no longer uploads the photo again
- Checked on an emulator against the demo AURI provider: captions with a hashtag taken off, ideas for 3 days, and a photo described by AURI, corrected, then posted with one upload and the corrected description

### ✅ Chat: voice and video calls (2026-12-14)
- Voice and video call buttons in each accepted chat, for two people or a group (up to 8, each phone connected to each other one). Someone calling opens the call screen over whatever is showing, with the phone's ringtone, and Answer or Decline
- In a call: mute, camera on or off, switch camera, speaker, hang up, and how long it has lasted. In video calls the others fill the screen and this phone's camera is a small picture in the corner; a group shows everyone in tiles. Calling someone who is already in a call declines it for them
- The call says how it ended: no answer, missed, declined, already a call in this chat, or couldn't connect (and, without a relay on the server, that the network may block calls)
- WebRTC comes from the LiveKit library the app already has for lives, so nothing new was added. How the phones set up their connections is written down in `Backend/docs/API.md`, so a web client can join the same calls
- Checked on two emulators against the local server and a local TURN relay: a voice call and a video call (pictures both ways) connected through the relay, and hanging up, declining and giving up before an answer all ended the call on both phones and on the server. The emulators have no sound, so sound in a call wasn't heard
- While the app is closed, a call rings like a phone call: a notification with Answer and Decline that shows over the lock screen and keeps ringing until answered, declined, or the caller gives up (then it disappears). Answer opens the call and answers it; Decline declines without opening the app
- A call goes on in the background (Home, Back or the lock screen) with an ongoing-call notification to come back or hang up, and the chat connection stays open for it
- Call history, from the phone icon at the top of Chats: who, incoming or outgoing, missed (in red) or declined, how long, when, and a button to call back
- Checked on two emulators with real Firebase pushes: ringing with the app closed, Answer, Decline, the caller giving up, a call kept going for a while in the background and hung up from the notification, and the history afterwards

### ✅ Background uploads and drafts (2026-12-25)
- Sharing a post, reel or story closes the form at once and uploads in the background, also after leaving or closing the app, with a notification. One goes at a time, in the order they were shared
- A bar above the tabs shows what's on its way: progress, waiting, or why the server refused it, with Try again, Edit, stop (kept as a draft) and Delete. Once the server is making the post it can't be stopped any more
- Without a connection it waits and goes on by itself. Photos already uploaded aren't uploaded again, and the server never makes two posts from the same one, even if its answer got lost (ADR-050)
- Leaving an unfinished form offers to save it as a draft. Drafts are in the create sheet with their number, open again as they were (photos, tags, place, sound, audience), and are deleted when signing out; the log-out question says how many there are
- Checked on the emulator against the local server through a proxy that slows, cuts or changes the connection: a draft kept after the app was killed, a reel uploading with the app in the background and again after it was killed halfway, a post whose answer got lost, one shared offline, one refused and tried again, and a story stopped and shared later from its draft. Each arrived exactly once

### ✅ Camera in the app (2026-12-25)
- New story and New reel open VYRA's own camera, with the gallery one tap away; New post still opens the gallery and has a "Take photo" tile. Phones without a camera go to the gallery
- Photos for posts, photos and videos (up to 60 seconds) for stories, videos (up to 3 minutes) for reels. Front and back camera, flash, tap to focus, pinch to zoom. Selfies come out as the preview showed them, and holding the phone sideways makes a sideways picture
- The camera is asked for when it opens and the microphone only for a video; without the microphone, videos are recorded without sound and it says so. After refusing for good, "Allow" leads to Android's settings
- Back throws a recording away and stays in the camera. Leaving the app stops the recording and keeps it
- Built with CameraX 1.7 (free, by Google). Videos are 720p H.264 with AAC sound, about 45 MB a minute at most. What the camera makes stays in the app's cache until the form closes, and is deleted on signing out
- Checked on the emulator against the local server: refusing and allowing, a story photo and a story video shared, both cameras, a recording thrown away, one stopped at its limit, a reel recording kept after leaving the app, and a selfie in a post

### ✅ Managing communities (2026-12-25)
- "See members" on a community's page: everyone in it, newest first, with search and a Team filter for those who run it. In a private community only members see it
- Manage, for moderators and up, shows what the role allows. Moderators: remove or ban people below them (with a reason), lift bans, answer requests and read the moderation log. Admins also edit the community (name, description, rules, topics, private or public) and make moderators. The owner also makes admins, hands the community over and deletes it (by typing its name)
- Making a private community public asks first, since it opens every post and lets in everyone waiting. The former owner stays as an admin and can then leave
- New communities can have topics too, and a taken address now says so
- Authors edit their own community posts (text and link), from the community or the post; they then say "Edited". Moderators see removed posts with the reason under Manage, and can restore them (a pin doesn't come back)
- Backend: the member list takes `q` and `role=team`, and opening a community clears the moderators' notifications about requests; the posts list takes `removed=true`
- Fixed: the app let people type more than the server accepts (name, description and posts)
- Checked on the emulator against the local server, each step compared with the database: a ban with a reason and lifting it, a new role, search and filter, editing, opening a private community, handing over (also without a connection, which changes nothing), and deleting

### ✅ Editing listings (2026-12-25)
- Organizers edit their listings from the ⋮ menu, in the form they were made with. A listing keeps its time zone, dates that weren't touched stay as they were, and leaving with changes asks first
- An end time (for listings with a start) and up to 5 topics, when creating and when editing. An end on the same day shows as just the time
- Tapping the bookmark of a saved listing with a date changes its reminder, or removes it from saved
- Backend: `viewer_remind` on listings; a new deadline or start is reminded of again
- Fixed on the server: a closed listing could be edited into a scam and reopened without the check; and a listing that staff had approved after the check went back into hiding after any edit, without reaching the staff queue. Now only new wording is checked, closed listings included
- Checked on the emulator against the local server and its database: editing topics and times, taking the end away, a scam-like edit to a closed listing, and turning a reminder off

### ✅ Planned and community lives (2026-12-25)
- "Go live" has a When choice: now, or a day and time that's still to come. A planned live waits under Coming up (soonest first); its host can go live from it early or late, change its time or cancel it. Leaving a live that isn't planned before going on air still deletes it
- Who can watch has a third choice, Community, with a list of the person's own. A community's page has Live video for members: its lives on air and coming up, and Go live set to that community
- Someone waiting on a planned live joins by itself within 15 seconds of its start, and is told if it's cancelled
- Fixed on the server: a time in the past was accepted, lives still being set up showed under Coming up, someone who had left or been removed from a community could still start a live planned there, and changing a live's settings could overwrite its viewer count. The time can be changed until it starts; others stop seeing a planned live an hour after its time
- The date picker is shared with opportunities now, and no longer blocks today in the evening west of Greenwich
- Checked on the emulator against the local server, its database and a local LiveKit server: planning from a community, moving, going live from the plan with video, waiting as a viewer, and cancelling

### ✅ Reminders for planned lives (2026-12-25)
- The host is reminded 15 minutes before a planned live (`LIVE_REMINDER_LEAD_MINUTES`). Viewers get a Remind me button on it: a push before it, and one when it starts, also without following the host. A new time brings a new reminder; someone who sets a time or reminder within those 15 minutes isn't told again a minute later. Push only, with the time in the phone's own zone, and none after the start
- Backend: `lives/{id}/reminder/`, `viewer_remind`, a task every minute, reminders deleted when the live ends and part of "Download your data"
- Fixed for every reminder (lives, listings, missions): one that came while the app was open was dropped, and tapping a listing or mission reminder opened the notifications list instead of what it was about
- Fixed: with a chat, profile, live, listing, community or mission on screen, tapping a notification about another one stayed on the first
- Fixed: since 2026-12-20 (ed4ded2) shrunk builds, release included, crashed right after signing in, because shrinking renamed a type that navigation looks up by name. `app/proguard-rules.pro` now keeps every VYRA enum. Only running a shrunk build shows this kind of crash; building it, tests and lint don't
- Checked on the emulator with real Firebase pushes, app open and in the background. The shrunk build installs as its own app (`com.vyra.app.dev.minified`): planning, moving and reminders of lives and editing listings were checked in it

### ✅ Security activity and the two-factor QR code (2026-12-25)
- Settings > Security activity lists sign-ins, wrong passwords and codes, and changes to the password, email, two-factor and linked accounts, newest first, with the device, IP address and exact time. Password and Where you're signed in are one tap away
- Two-factor setup shows a QR code for an authenticator app on another device. It's drawn on the phone (ZXing), dark on white in both themes; opening an app on the same phone and typing the key still work
- Backend: security events keep the device's name and platform, shown by `me/security-events/`; the name is in "Download your data" too. Older events have no device name
- Checked on the emulator in the shrunk build: the code was read back from screenshots in dark and light, and two-factor turned on with the key it held

### Known limitations
- Calls: a phone whose user force-stopped VYRA doesn't ring until VYRA is opened again (Android delivers no pushes to it, as for every app). The ongoing-call service needs a foreground-service declaration (phone call, microphone, camera) in the Play Console before upload. Speaker and earpiece are the only choices (no Bluetooth picker). Not tried on real phones or between networks without a public relay
- Search finds people only. Opportunities: people who said they're interested aren't told when a listing changes, and a listing can't be put in a community from the app; the safety notice is the app's own text. Live: only a planned live's time can be changed, not its title or audience, and people with a reminder aren't told when it's cancelled, the live keeps going only while the host's app is open (Android stops the camera in the background), and a host whose app is closed leaves the live on air until the server's time limit (4 hours), with no video. Edit post can't add, remove or reorder photos. A language chosen in the phone's own settings isn't told to AURI; one chosen in VYRA is.
- AURI has only run against the demo provider; a real model is untested (it costs money). What AURI is told about someone, and the list of what it never sees, come from the server in English
- Chat: no translation. Admins can't make others admins (the server has no way to yet). Voice notes can't be listened to before sending, and their length comes from the phone. Messages from VYRA itself ("@amina left") are in English
- Chat needs a connection: messages are never saved on the phone, so nothing shows offline after a restart, and an unsent message is lost if Android closes the app. Outside the app, new messages come as a push
- Reels: a sound can't be heard on its own before using it (the server gives no link to the sound alone; its page plays nothing until a reel is opened), only used as a whole from the start, and not mixed with the video's own sound. Posts in Home and on profiles still have the short menu, not the long-press sheet. Shared links are `vyra://posts/…`, which open only where VYRA is installed and which most apps don't make tappable, until production has a web domain with App Links (`POST_SHARE_URL`). Find similar doesn't show the related hashtags (the app has no hashtag page yet)
- New post takes photos only. The camera records one clip at a time: no several clips in one reel, filters, text or stickers, countdown, or hearing a chosen sound while recording. Its photos and videos aren't saved to the phone's gallery
- Views are counted for reels, not for posts in the Home feed
- Drafts and waiting uploads are only on the phone they were made on, and go when signing out. What's on a form is lost if Android closes the app before it's shared or saved as a draft. An interrupted video upload starts over
- A photo's small preview on the New post screen was blank once; four more tries were fine, and the cause is unknown
- Continue with Google is set up for dev builds signed on the owner's computer (client "VYRA Dev Android"), and both sign-up and signing back in worked there with a real Google account. Another computer's debug key, and later the release key, each need their own Android OAuth client. Two-factor sign-in was tested on an emulator (2026-12-18: wrong code, authenticator code, recovery code)
- Links in emails use `vyra://`, which another app could also claim. Before launch, use HTTPS App Links on the real domain
- The server's error messages are always in English. The Swahili text needs a check by a native speaker
- Staging and prod have no server address, signing key or Firebase app yet. Calls don't ring: a call push is ignored until calls are built
- No UI tests yet; not run on a real phone; the CI workflow hasn't run. The accessibility scan was automated, not a TalkBack walkthrough
