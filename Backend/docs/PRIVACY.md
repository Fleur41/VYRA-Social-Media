# Privacy and security checklist (backend, Phase 1–2)

| Area | Status |
|---|---|
| Passwords hashed with Django's PBKDF2 and checked by validators | ✅ |
| Same login error whether or not the account exists; password reset doesn't reveal accounts | ✅ |
| Rate limits on login, register, reset, uploads, comments, follows, reports | ✅ |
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
| Push notifications without private content in the payload | ⏳ Phase 4 |
