# Privacy and security checklist (backend, Phases 1–7)

| Area | Status |
|---|---|
| Passwords hashed with Django's PBKDF2 and checked by validators | ✅ |
| Same login error whether or not the account exists; password reset doesn't reveal accounts | ✅ |
| Rate limits on login, register, reset, uploads, comments, follows, reports, messages, calls | ✅ |
| Security audit log (`SecurityEvent`) with no secrets or tokens | ✅ |
| Sign in with Google or Apple: ID tokens verified on the server, VYRA reads only the account id, email and name; an existing account is never linked automatically; linked providers are in the data export | ✅ |
| Product analytics are anonymous daily totals (no user column, no per-person events, no analytics SDK on the server); active users are de-duplicated with an expiring keyed hash in the cache, never stored; staff-only with two-factor | ✅ |
| Anti-spam checks read only the text being written; stopped writes are logged by rule, never with the text, and deleted after 90 days | ✅ |
| Refresh token rotation and blacklist; immediate access-token revocation | ✅ |
| Object-level authorization for posts, comments, likes, saves, reports, lists | ✅ |
| Block, mute, private accounts, close friends | ✅ |
| EXIF/GPS stripped from uploaded images | ✅ |
| Metadata stripped from uploaded videos (phones can record location in the file): every video is transcoded without metadata and the original deleted before others can see it | ✅ |
| Documents sent in chats (PDF, Office) keep their own author fields | ⚠️ stated in the privacy policy |
| Location is optional, free-text and coarse; no GPS collected | ✅ |
| Private S3 bucket with signed, expiring media URLs (configuration) | ✅ (needs production bucket) |
| Account deletion: user, posts, media files, comments, likes, follows, notifications removed | ✅ |
| Reports filed by a deleted user stay for moderation, with the reporter set to null | ✅ by design |
| Data export ("Download your data"): password re-entry, a ZIP built in the background, a signed short-lived link, deleted after 7 days or when the account is deleted | ✅ |
| Exports leave out other people's messages, internal moderation notes, reporters and device push tokens | ✅ |
| Account deletion on the web without the app (`/account/delete/`), with what's kept and for how long stated on the page | ✅ |
| Messages a deleted account sent stay in recipients' chats (sender shown as deleted); attachments are removed. Stated on the deletion page; must also be in the privacy policy | ✅ decided (ADR-046) |
| Account deletion repairs counters on other people's content and hands community ownership to the next most senior member | ✅ |
| Malware scanning of uploads | ⏳ needs a provider |
| Moderation appeals: one per decision within 30 days, reviewed by a different moderator; suspended people can appeal without signing in | ✅ |
| Restrict: the restricted person isn't told, and their hidden comments and receipts are handled server-side | ✅ |
| Where you're signed in: each device's name, platform, app version and last IP are shown only to you; you can sign any device out. Signed-out or unused sessions are deleted after 30 days | ✅ |
| Email confirmation links are signed, expire after 3 days and stop working if the address changes | ✅ |
| Changing the email needs the password and a confirmation from the new address; the old one is told; addresses never confirmed are deleted after 3 days; a waiting one is in the data export | ✅ |
| Acceptance of each Terms/Privacy version is recorded (version, time, IP) for as long as the account exists, and included in the data export | ✅ |
| Message reports send only the reported message to moderators, never the rest of the chat | ✅ |
| Problem reports: screenshots have metadata removed; the support email carries no details; closed reports are deleted after a year | ✅ |
| Your activity: your likes, comments, views and Not interested choices are listed only to you, with bulk removal; time spent is a per-day total kept 90 days | ✅ |
| Post views: who saw a post is never shown to anyone; view records are deleted after 90 days (counts stay); post view and share counts are visible only to the author, reel views to everyone | ✅ |
| Expired stories never served as stories; media purged within 15 minutes of expiry unless you added the story to a highlight or turned on Story archive (off by default) | ✅ |
| Story viewer lists and view counts visible only to the author | ✅ |
| Hide your story from specific people (stories and highlights); they aren't told. Story replies are private direct messages that follow your message-request settings; the story preview disappears when the story does | ✅ |
| A reported story is kept past 24 hours only until a moderator decides | ✅ |
| Downloads only with creator permission, through expiring links, with an audit log | ✅ |
| Audio export only for original sound whose creator opted in | ✅ |
| Translation is user-triggered and limited to visible content; originals untouched; provider configurable | ✅ |
| Visual-search query images processed in memory, never stored; only public, visible content searched | ✅ |
| Push notifications carry no private content ("New message from @x", ids only); none for muted chats or when turned off | ✅ |
| Community, live, listing and mission notifications each have their own switch; pushes name only the person, community or mission, never the note sent with interest in a listing; declining a join request is silent and approvals don't name the moderator | ✅ |
| Devices removed on logout-all or password change; unregistered FCM tokens pruned | ✅ |
| Conversations and attachments are member-only (404 to everyone else); attachments never public | ✅ |
| Message requests for non-followers, a 3-message cap, silent decline, an option to turn requests off | ✅ |
| Blocked users can't message, add each other to groups, or call | ✅ |
| Read receipts can be turned off and are mutual | ✅ |
| Unsend within 15 minutes removes the body, attachment, reactions and cached translations | ✅ |
| Direct messages are never auto-translated, analysed or used for personalisation; translation only when a member asks | ✅ |
| Admin shows message metadata only; bodies are excluded from the admin form | ✅ |
| Staff and moderators need two-factor authentication for the admin and the moderation queue; anyone can turn it on; authenticator secrets encrypted, recovery codes hashed | ✅ |
| Calls: media is peer-to-peer (WebRTC), never stored or relayed through Django; signaling is not persisted | ✅ |
| TURN credentials are short-lived (HMAC); no long-lived TURN secret ships in the app | ✅ |
| End-to-end encryption of messages | ⏳ Not in the MVP. Messages are encrypted in transit (TLS) and at rest (database or disk encryption at the host). |
| AURI is off when no provider is configured (an honest 503); it can be turned off per user (`auri_enabled`) | ✅ |
| AURI never acts on its own: every post, message, follow or mission is a draft that needs explicit confirmation, runs with the user's permissions, and is reported only when the backend confirms it | ✅ |
| AURI never reads private messages or private content the user can't see; tools follow the same visibility rules | ✅ |
| AURI alt text: an image goes to the AI provider only when the person asks, only their own upload, without metadata; nothing is saved | ✅ |
| AURI uses interests only with personalization on; `auri/context/` shows exactly what it is told | ✅ |
| Other users' content is passed to the model as untrusted data (prompt-injection defence) | ✅ |
| AURI history: users can clear or delete it; with `auri_save_history` off, conversations are deleted 24 hours after the last activity | ✅ |
| AI logs and admin hold ids, statuses and token counts only, never prompt or reply text | ✅ |
| AI quotas per user, a global daily budget and a rate limit; the provider key stays on the server | ✅ |
| AURI replies can be reported (feedback `report`) and land in the staff queue; only the reply is captured, never the prompt | ✅ |
| Missions: progress comes only from real activity; reminders are opt-in and contain no private content | ✅ |
| Prompts and replies are sent to the configured AI provider (Anthropic) for processing; this needs disclosure in the privacy policy | ⏳ legal copy |
| Reports never reveal the reporter, to the reported person or in the staff queue | ✅ |
| Reported text is snapshotted as evidence and cleared 90 days after the report is resolved | ✅ |
| Moderation decisions are shown to the affected person with the reason; internal notes stay with staff; pushes carry no content | ✅ |
| Suspension signs out every device, hides the account's content and ends its live; staff can't be suspended from the queue | ✅ |
| Community moderators act only on people below their role; every action is in the community mod log | ✅ |
| Private communities: posts, members and community lives are members-only | ✅ |
| Opportunities show who posted them, carry a safety notice and never promise employment; scam-pattern listings are held for review | ✅ |
| Opportunity responses are visible only to the organizer; reminders are opt-in and contain only the title | ✅ |
| Location on listings is optional, coarse free text; no coordinates | ✅ |
| Live video goes through the media server (SFU), never Django; tokens are short-lived and viewers can't publish | ✅ |
| Lives aren't recorded (stated on every session); live chat is deleted 30 days after the live ends | ✅ |
| Hosts can remove viewers and delete chat; blocked users can't see or join each other's lives | ✅ |
| Live provider data processing (LiveKit Cloud, if used) needs disclosure in the privacy policy | ⏳ legal copy |
| Date of birth required at sign-up; under 13 refused and nothing stored; birth date never shown to others | ✅ |
| Teens (13–17): private by default, messages only from people they follow, live at 16+, no AURI (18+); all limits configurable per market | ✅ |
| Accounts from before age collection are `unknown` until they add a birth date (treated as adults; see ADR-026) | ⚠️ policy decision |
| Self-declared age only; no age verification or estimation | ⏳ needs a provider and policy |
| Mentions and tags need the person's consent (everyone / people they follow / no one, optional tag review), never reach people who can't see the post, and can be removed by the tagged person for good | ✅ |
| Search and Explore use the same visibility rules as feeds; hashtag counts and trending count public posts only; recent searches aren't stored on the server | ✅ |
| Home, Reels and Explore explain each recommendation; interests and your own activity are used only with personalization on; "Reset recommendations" forgets past activity; a Latest (newest-first) Home is available | ✅ |
| Error tracking (Sentry) is optional and sends no request bodies, cookies, query strings, user details or AI prompts/replies; signed tokens are scrubbed from URLs | ✅ |
| Metrics are labelled by route name, never raw paths or user ids, and served only with a bearer token | ✅ |
| API schema and docs are staff-only in production | ✅ |
| Encrypted, checksummed database backups with a tested restore (`scripts/restore_drill.sh`) | ✅ (needs a backup bucket) |
