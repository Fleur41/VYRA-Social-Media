# Roadmap and cost control

Status as of 2026-12-06. The backend covers the build prompt's phases 1–7 and the Phase 8
completion work; see `IMPLEMENTATION_STATUS.md` for the detail and known limitations.

## Roadmap

### 1. Finish the backend before launch
- ✅ **Video transcoding** (2026-12-04): metadata-free H.264 MP4 for every video, plus 720p and 480p
  versions of post and reel videos (ADR-041). HLS follows the CDN.
- ✅ **Staff hardening** (2026-12-04): two-factor authentication required for staff and moderators, optional admin network allowlist and path (ADR-042). Still to do: name the moderators.
- ✅ **Sign in with Google and Apple** (ADR-043), **more AURI drafts and alt text from photos**
  (ADR-044), **automatic anti-spam checks** (ADR-045) and **product analytics as anonymous daily
  totals** (ADR-047).
- **Real providers in staging:** one live AURI conversation, FCM pushes to an
  Android phone. Each needs keys or an account and some cost money, so each is a deliberate
  decision. ✅ Translation ran against a real LibreTranslate server (2026-12-07), but its Swahili and
  Hindi aren't good enough for launch (ADR-010); still to do: compare Google Translate. ✅ Live video
  ran on a real local LiveKit server (2026-12-07, ADR-023); still to do: phones over the internet.
  ✅ Calls ran through a real local TURN relay (2026-12-07), and between two Android emulators (2026-12-14); still to do: a public relay and real phones.
  ✅ Firebase delivered our pushes to a browser (2026-12-07) and to the Android app on an emulator (2026-12-10); still to do: a real phone.
  ✅ Google sign-in worked with a real Google account on the web (2026-12-07) and in the Android app on an emulator:
  sign-up (2026-12-08) and signing back in (2026-12-18); still to do: a real phone, the release key, and Apple if wanted.
  ✅ Media on an S3-compatible server (SeaweedFS) and email over SMTP (Mailpit) ran locally (2026-12-14): uploads,
  signed links, video transcoding, downloads, chat files, data exports, the app's feed, and the reset and
  confirmation emails; still to do: the real bucket and SMTP provider chosen for launch.
- ✅ **Product decisions** (2026-12-06, ADR-046): no crossposting at launch (the share sheet covers
  sharing); the AURI crown is the brand mark, not a premium tier; messages from deleted accounts keep
  their text, shown as from a deleted account.
- **Launch checklist:** `DEPLOYMENT.md` "Before the first public launch" and the Play submission list
  in `PLAY_DATA_SAFETY.md`.

### 2. Android app (`Mobile/`)
Started 2026-12-07. Order, following the build prompt's module plan:
1. ✅ Core: design system, networking with token refresh, Room cache, DataStore, navigation. Auth too.
2. ✅ Follow graph, home feed with paging, create post, comments, people search (2026-12-08).
   ✅ Profile editing, reporting and blocking (2026-12-08). ✅ Onboarding (2026-12-10).
3. ✅ Stories and reels with playback (2026-12-08). Story rings on profiles and highlights (watch, create, edit and
   delete them, add from the viewer or the story archive) done 2026-12-14. Reels long-press sheet with downloads, caption translation,
   find similar and sharing outside VYRA done 2026-12-14. Sound pages and reusing a sound (the worker now puts
   the sound into the video) done 2026-12-14.
4. ✅ Chat over WebSockets, sharing posts, story replies (2026-12-08); notifications and pushes that open the right
   screen (2026-12-10); voice notes, files and managing groups (2026-12-14); voice and video calls (2026-12-14), ringing while the app is closed, calls that
   keep going in the background, and call history (2026-12-14).
5. ✅ AURI chat with streaming and draft confirmation, missions (2026-12-10). AURI's caption, ideas and alt-text
   tools in the create screens (2026-12-14).
6. ✅ Communities, opportunities, live, settings (including devices, legal, report a problem). Communities,
   opportunities, settings and live done (2026-12-10).
7. ✅ Hardening: accessibility, offline states, LeakCanary in debug (2026-12-10). Play internal testing is ready to
   upload but needs the owner's developer account and upload key (steps in `Mobile/README.md`).

### 3. After launch, driven by real usage
- Automatic content classifiers (images, text toxicity; spam already has rule-based checks) as moderation load grows.
- Malware scanning of uploads.
- Search on a dedicated engine (OpenSearch) if PostgreSQL trigram search slows down.
- Embedding-based visual search and recommendations, replacing perceptual hashes.
- Region-aware trending, only with an explicit opt-in.
- Spending points (rewards), once there's a clear, non-cash use.
- End-to-end encryption for direct messages (a large change: search, moderation and multi-device
  all change with it).

## Cost control

Every paid service is off by default (`*_PROVIDER=disabled`) and answers with an honest 503 until
it's configured. Fake providers exist for tests only, and production refuses to start with them
(deploy check `vyra.E001`). Watch these through the metrics endpoint and the providers' billing
dashboards; alert at 50% and 80% of each monthly budget.

| Area | What drives cost | Controls already built | Next lever |
|---|---|---|---|
| **AURI (AI)** | tokens in and out per reply; tool rounds; conversation history sent each turn | `AURI_DAILY_REQUESTS` (50) and `AURI_DAILY_TOKENS` (300k) per person; `AURI_GLOBAL_DAILY_TOKENS` hard cap; `AURI_MAX_OUTPUT_TOKENS` (8000); `AURI_MAX_TOOL_ROUNDS` (4); `AURI_HISTORY_MESSAGES` (20); prompt caching of the system prompt; `AURI_EFFORT`; 18+ only | a smaller model for captions and ideas; lower effort by default; tighter daily caps for new accounts |
| **Translation** | characters translated | cache per text, language and model version (each text is translated once per language); user-triggered only, never bulk; captions only when asked | per-user daily character cap; self-hosted LibreTranslate for common pairs |
| **Media storage** | stored bytes, especially video; backups; worker CPU for transcoding (`VIDEO_PRESET`, `VIDEO_CRF`) | size caps (10 MB images, 200 MB video, 25 MB files); expired stories purged every 15 min; orphan uploads purged after 24 h; exports deleted after 7 days; closed problem reports after a year; deleted accounts remove their files | (done: originals replaced by transcoded files, smaller versions for posts and reels) lifecycle rules moving old media to cheaper storage classes |
| **Bandwidth (egress)** | media views, video above all | signed URLs (no hotlinking), thumbnails for previews, 720p and 480p versions the app can choose on slow or metered connections, downloads throttled (30/hour) | a CDN in front of the bucket; HLS adaptive streaming |
| **Search and recommendations** | database CPU for trigram search and ranking | trigram indexes; ranking candidates capped per request; results cached per user with a version bump on settings changes; search throttled | read replica; dedicated search engine only when measured necessary |
| **Visual search** | CPU for hashing and comparisons | perceptual hashing on our servers (no per-call fee); `VISUAL_SEARCH_CANDIDATES` (20,000) cap; throttled (30/hour); query photos never stored | an embedding index when it pays for itself |
| **Real-time (chat, calls, live)** | open WebSockets; TURN relay bandwidth; SFU minutes | Redis channel layer across instances; group calls capped at 8 (mesh); TURN credentials short-lived; lives capped at `LIVE_MAX_HOURS` (4) and ended when stale; live 16+; no recording | an SFU for larger calls; hosting LiveKit ourselves at scale |
| **Push** | FCM is free; the cost is worker time | batched sends (500 per call); invalid tokens pruned; per-type settings; live fan-out in batches | collapse keys for bursts (already used for chats and missions) |
| **Email** | messages sent | verification and reset throttled (5/hour); support email carries only an id | – |

### Budget guardrails before launch
1. Set `AURI_GLOBAL_DAILY_TOKENS` to the daily AI budget divided by the provider's price per token.
2. Set provider-side spending limits (Anthropic, Google Cloud, LiveKit) as a second stop.
3. Turn on bucket lifecycle rules and a monthly storage alert.
4. Run the staging load test (`loadtest/`) at expected launch traffic and size workers from it.
