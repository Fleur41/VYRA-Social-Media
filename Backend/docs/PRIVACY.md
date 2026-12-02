# Privacy and security checklist (backend, Phases 1–4)

| Area | Status |
|---|---|
| Passwords hashed with Django's PBKDF2 and checked by validators | ✅ |
| Same login error whether or not the account exists; password reset doesn't reveal accounts | ✅ |
| Rate limits on login, register, reset, uploads, comments, follows, reports, messages, calls | ✅ |
| Security audit log (`SecurityEvent`) with no secrets or tokens | ✅ |
| Refresh token rotation and blacklist; immediate access-token revocation | ✅ |
| Object-level authorization for posts, comments, likes, saves, reports, lists | ✅ |
| Block, mute, private accounts, close friends | ✅ |
| EXIF/GPS stripped from uploaded images | ✅ |
| Location is optional, free-text and coarse; no GPS collected | ✅ |
| Private S3 bucket with signed, expiring media URLs (configuration) | ✅ (needs production bucket) |
| Account deletion: user, posts, media files, comments, likes, follows, notifications removed | ✅ |
| Reports filed by a deleted user stay for moderation, with the reporter set to null | ✅ by design |
| Data export endpoint | ⏳ Phase 7 |
| Malware scanning of uploads | ⏳ needs a provider |
| Moderation appeals | ⏳ Phase 6 |
| Expired stories never served; media purged within 15 minutes of expiry | ✅ |
| Story viewer lists and view counts visible only to the author | ✅ |
| Downloads only with creator permission, through expiring links, with an audit log | ✅ |
| Audio export only for original sound whose creator opted in | ✅ |
| Translation is user-triggered and limited to visible content; originals untouched; provider configurable | ✅ |
| Visual-search query images processed in memory, never stored; only public, visible content searched | ✅ |
| Push notifications carry no private content ("New message from @x", ids only); none for muted chats or when turned off | ✅ |
| Devices removed on logout-all or password change; unregistered FCM tokens pruned | ✅ |
| Conversations and attachments are member-only (404 to everyone else); attachments never public | ✅ |
| Message requests for non-followers, a 3-message cap, silent decline, an option to turn requests off | ✅ |
| Blocked users can't message, add each other to groups, or call | ✅ |
| Read receipts can be turned off and are mutual | ✅ |
| Unsend within 15 minutes removes the body, attachment, reactions and cached translations | ✅ |
| Direct messages are never auto-translated, analysed or used for personalisation; translation only when a member asks | ✅ |
| Admin shows message metadata only; bodies are excluded from the admin form | ✅ |
| Calls: media is peer-to-peer (WebRTC), never stored or relayed through Django; signaling is not persisted | ✅ |
| TURN credentials are short-lived (HMAC); no long-lived TURN secret ships in the app | ✅ |
| End-to-end encryption of messages | ⏳ Not in the MVP. Messages are encrypted in transit (TLS) and at rest (database or disk encryption at the host). |
