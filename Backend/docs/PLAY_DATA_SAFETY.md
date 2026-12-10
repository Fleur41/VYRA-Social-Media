# Google Play data safety: backend checklist

This is the backend's half of the Play Console "Data safety" form. The final answers also depend on the Android app and every SDK it ships (for example Firebase Messaging and Crashlytics, if used), so review this again when the app exists and before submitting. It isn't legal advice.

Play's definitions that matter here:
- **Collected** = sent off the device to our servers. Data processed only on the device, or processed ephemerally and not stored, isn't "collected".
- **Shared** = transferred to a third party. Processors acting for us (service providers) and transfers the user starts and expects (posting publicly) don't count as sharing.

## Data collected

| Play category → type | What VYRA stores | Required? | Purposes |
|---|---|---|---|
| Personal info → Name | Display name | Optional | App functionality |
| Personal info → Email address | Account email | Required | Account management, app functionality (password reset) |
| Personal info → User IDs | Username, account id | Required | App functionality, account management |
| Personal info → Other info | Date of birth (age rules only, never shown); bio, website | DOB required; others optional | App functionality (age safeguards), account management |
| Location → Approximate location | Only free text the user types (profile location, post place name, listing city); no GPS or coordinates | Optional | App functionality. *Decision:* free text may be declared as "Other info" instead; confirm with the Play guidance at submission. |
| Messages → Other in-app messages | Direct and group messages, community posts and comments, live chat | Optional | App functionality |
| Photos and videos → Photos, Videos | Posts, reels, stories, avatar, message attachments (EXIF/GPS stripped from images; videos transcoded without metadata) | Optional | App functionality |
| Audio files → Voice or sound recordings; Other audio | Voice notes; original audio from reels | Optional | App functionality |
| Files and docs | Message attachments (documents) | Optional | App functionality |
| App activity → App interactions | Likes, saves, follows, story views, post views (kept 90 days), shares, time in the app per day (kept 90 days), downloads log, mission progress and points | Optional | App functionality, personalization (only with personalization on), Analytics (counted only into anonymous daily totals, ADR-047) |
| App activity → Other user-generated content | Posts, comments, opportunities, AURI conversations (deleted after 24 h if history is off) | Optional | App functionality |
| App activity → In-app search history | Not stored (search runs per request) | — | Not collected |
| App info and performance → Crash logs, Diagnostics | Server-side error reports (Sentry) without personal data. The Android app has no crash or analytics SDK | — | Analytics (stability) |
| App info and performance → Other app performance data | Problem reports the user sends: description, optional screenshot (metadata removed), app version, device model, OS version (deleted a year after closing) | Optional | App functionality (support) |
| Device or other IDs | FCM push token, platform, app version, locale; per sign-in device name, platform, app version and last IP (deleted 30 days after sign-out or last use) | Push optional; sign-in sessions required | App functionality (notifications), account management and security (device list) |
| Contacts, Calendar, Financial info, Health and fitness, Web browsing | Not collected | — | — |

Calls: audio and video go peer-to-peer (or through TURN) and are never stored; call metadata (who, when, status) is stored. Live video goes through the SFU and isn't recorded.

## Service providers (processors, not "sharing")

| Provider | Data | When |
|---|---|---|
| Anthropic (AURI) | The user's AURI messages and the context shown in `auri/context/`; one of their own photos when they ask for alt text | Only when the user uses AURI (18+) |
| Google, Apple (sign-in) | Nothing is sent to them by the backend; the app's sign-in SDK talks to them, and the backend only fetches their public keys | Only when the user signs in with Google or Apple |
| LiveKit | Live video and participant identity | Only during lives |
| Translation provider (if configured) | The text the user asked to translate | Only when the user taps translate |
| Firebase Cloud Messaging | Push token and content-free notification text | When push is on |
| Sentry (if configured) | Error details without personal data | On server errors |
| Cloud host, database, object storage, email | Everything above, as our infrastructure | Always |

All of these need to be named in the privacy policy.

## Security practices (form answers)

| Question | Answer | Notes |
|---|---|---|
| Data encrypted in transit | Yes | HTTPS/WSS only; HSTS in production |
| Users can request data deletion | Yes | In app: Settings → Delete account (`POST me/delete/`). Web link for the Play Console: `https://<api domain>/account/delete/` ✅. It names VYRA, lists what's deleted and what's kept (and for how long), and deletes with the account's login and password; people who can't sign in are pointed to `SUPPORT_EMAIL` |
| Users can download their data | Yes (not a form question, but say it in the policy) | `me/export/` |
| Committed to Play Families policy | Not applicable unless targeting children. VYRA's minimum age is 13; declare the target audience as 13+ and describe the teen safeguards (private by default, messages only from people they follow, live 16+, AURI 18+) |
| Independent security review | No (optional) | |

## The Android app

Permissions in the release build (`aapt2 dump badging` on the prod release APK):

| Permission | From | Why |
|---|---|---|
| `INTERNET`, `ACCESS_NETWORK_STATE` | App | Talking to the server; knowing when the phone is offline |
| `POST_NOTIFICATIONS`, `WAKE_LOCK`, `c2dm…RECEIVE` | App, Firebase Messaging | Pushes, asked for at a helpful moment |
| `CAMERA`, `RECORD_AUDIO`, `MODIFY_AUDIO_SETTINGS`, `BLUETOOTH` (Android 11 and older) | LiveKit | Going live, asked for only then; audio routing to headsets |
| `USE_BIOMETRIC`, `USE_FINGERPRINT` | Credential Manager | Google sign-in and passkeys; VYRA itself doesn't use them |

No location, contacts, storage or media permissions (photos come from the system picker). LiveKit's screen-sharing
service and its foreground-service permissions are removed, so there's no foreground-service declaration to make.

SDKs that send data off the phone: Firebase Messaging (push token), Google sign-in through Credential Manager (only
when used), LiveKit (video and audio, only during a live, to our own LiveKit server). There's no analytics, ads or
crash SDK. LeakCanary is in debug builds only.

## Before submitting

- [x] Re-check every row against the Android app's manifest and SDK list (2026-12-10, above)
- [ ] Web account-deletion page reachable on the production domain and linked in the Play Console; its in-app menu paths match the Android app
- [ ] A real `SUPPORT_EMAIL` inbox, with a written process for verified deletion requests by email
- [ ] Privacy policy URL live, matching this table and naming the providers
- [ ] Target audience and content questionnaire (13+, user-generated content, messaging, live)
- [ ] UGC policy: in-app reporting (posts, comments, users, stories, direct messages, communities, lives, listings, AURI replies), blocking, restrict, hiding stories, appeals and the moderation queue are all in place ✅ (backend)
- [ ] AI-generated content policy: AURI replies can be reported from inside the app ✅ (backend); AURI is labelled as AI, and nothing is posted or sent without confirmation ✅ (backend)
- [ ] Content rating questionnaire (IARC): user interaction, shared content, unrestricted chat with message requests, live video
- [ ] Policy-sensitive features reviewed: downloads only with creator permission and no DRM bypass; no precise location; the Photo Picker instead of broad media permissions; the notification permission asked at a helpful moment; no background location
- [ ] App signing: Play App Signing turned on; the upload key stored outside the repository; release builds minified ✅ (the build signs with the upload key when given one; steps in `Mobile/README.md`)
- [ ] Internal testing track first (dev, staging and prod variants with separate application ids), then closed testing before production

The Play Console items need a developer account, which doesn't exist yet.
