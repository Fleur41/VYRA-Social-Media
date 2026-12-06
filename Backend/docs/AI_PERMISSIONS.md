# AI permission matrix

What each AI feature can read, what it can change, and who has to approve it. Everything
here is enforced on the server; the app only displays it. Code: `apps/auri/` (tools.py,
actions.py, prompts.py, quotas.py, orchestrator.py), `apps/translation/`, `apps/visual_search/`.

## Ground rules
- **AURI never acts on its own.** It can only draft. Publishing, sending, following and joining
  happen when the person confirms the draft in the app, through the same service and permission
  checks as doing it by hand (`auri/actions.py: confirm`). A failed confirmation is reported as
  failed, with the real API error; nothing is reported as done unless it was.
- **Least data.** AURI is told the username, display name, app language and, only with
  personalization on, the interests the person picked (`prompts.user_context`). `GET auri/context/`
  shows exactly that text, plus what's never used.
- **Never used by AURI:** private messages, media the person hasn't asked about (AURI has no image
  input yet), location, and anything the person can't see themselves. No conversations are used to
  train models.
- **Untrusted content.** Posts returned by tools are wrapped in `<untrusted_content>` and the system
  prompt says to treat them as data. Tool names are an allowlist; inputs are schema-checked
  (`tools._validate`); unknown tools and bad input become tool errors, never exceptions.
- **Age:** AURI needs 18+ (`AURI_MIN_AGE`). People can turn AURI off (`auri_enabled`).

## AURI tools (what the model can call)

| Tool | Reads | Scope check | Changes anything? | Confirmation | Limits |
|---|---|---|---|---|---|
| `search_public_posts` | recent posts matching a keyword or hashtag | only posts the person can see (same selector as the app, so blocked accounts are excluded); archived posts left out | no | – | 5 results, captions truncated, wrapped as untrusted |
| `trending_topics` | aggregate hashtag counts | public data only | no | – | top hashtags |
| `list_missions` | the mission catalogue and the person's own mission progress | own enrollments only | no | – | – |
| `get_my_profile` | the person's own public profile counts and bio | own account only | no | – | – |
| `propose_post` | – | – | creates a **draft** (`AuriAction`) | yes: `auri/actions/{id}/confirm/` publishes through `posts.services` | draft expires after `AURI_ACTION_TTL_SECONDS` (1 h); caption ≤ 2200 |
| `propose_message` | resolves a username | refuses blocked, inactive and own accounts | creates a draft | yes: sends through `messaging.services` (message requests, teen rules, blocks and restrict all apply) | body ≤ 1000; 1 h expiry |
| `propose_follow` | resolves a username | refuses blocked, inactive and own accounts | creates a draft | yes: follows through `social_graph.services` (private accounts get a request) | 1 h expiry |
| `propose_mission` | the mission slug | active missions only | creates a draft | yes: joins through `missions.services` | 1 h expiry |
| `search_communities` | communities matching a keyword or topic | only communities the person can see; private ones marked | no | – | 5 results, names and descriptions wrapped as untrusted |
| `search_opportunities` | open listings matching a keyword | only listings the person can see; never jobs | no | – | 5 results, wrapped as untrusted |
| `propose_join_community` | the community slug | refuses communities the person can't see or is already in | creates a draft | yes: joins through `communities.services` (private communities get a request) | 1 h expiry |
| `propose_opportunity_response` | the listing id | refuses listings that aren't visible and open, the person's own, or already answered | creates a draft | yes: responds through `opportunities.services` | message ≤ 1000; 1 h expiry |
| `propose_share_post` | the post id and a username | refuses posts the person can't see and blocked, inactive or own accounts | creates a draft | yes: sends a shared-post message through `messaging.services` | note ≤ 1000, may be empty; 1 h expiry |

Drafts can be edited before confirming (`PATCH auri/actions/{id}/`) and cancelled. AURI's reply says
"draft created, waiting for your confirmation"; the system prompt forbids claiming anything was done.

## AURI tools outside the chat

| Endpoint | Input sent to the AI provider | Output | Stored? |
|---|---|---|---|
| `auri/tools/captions/` | a description the person types (≤ 1000), tone, language | 3 captions, up to 6 hashtags | no |
| `auri/tools/ideas/` | a topic (≤ 300), days (1–14), language | a content plan | no |
| `auri/tools/alt-text/` | one of the person's own uploads (a video's thumbnail), as a downscaled JPEG without metadata, plus an optional note (≤ 300) | suggested alt text (≤ 500) | no: the person edits it and adds it to the post themselves |
| `posts/{id}/why/` | nothing: built from ranking signals on the server | the reasons a post was shown | no |

## Data sent to the AI provider (Anthropic)
- **Chat:** the system prompt, the user-context text above, the last `AURI_HISTORY_MESSAGES` (20)
  messages of that conversation, and tool results.
- **Images:** only through `auri/tools/alt-text/`, one image the person chose, their own upload.
- **Retention on VYRA:** conversations are kept while history is on (`auri_save_history`). With it
  off they're deleted 24 hours after the last activity. People can clear one conversation or delete
  all AURI history. Logs record token counts and status, not prompt text.
- **Cost and abuse limits:** `AURI_DAILY_REQUESTS` (50) and `AURI_DAILY_TOKENS` (300k) per person,
  an optional global daily cap (`AURI_GLOBAL_DAILY_TOKENS`), `AURI_MAX_OUTPUT_TOKENS` per reply,
  `AURI_MAX_TOOL_ROUNDS` (4) per turn, `AURI_TIMEOUT_SECONDS` (90 s), and the `auri` throttle (20/min).
- **Safety:** provider refusals end the turn honestly (with an optional server-side fallback reply,
  `AURI_REFUSAL_FALLBACK`); people can rate replies and report a harmful one (`auri_message`
  reports go to the moderation queue).
- **Disabled by default:** `AURI_PROVIDER=disabled` returns an honest 503. Tests use a fake
  provider; no paid calls run in CI.

## Translation

| What | Who can trigger | Sent to the provider | Stored |
|---|---|---|---|
| Post captions, comments | anyone who can see them | the text and target language | cached per text, language and model version; invalidated when the source changes |
| Chat messages | members of that chat, only when they ask | that one message | same cache; never automatic, never in bulk |

The original is never overwritten; responses carry `original_text`, `is_machine_translation` and a
notice. People can report a bad translation. Provider: `TRANSLATION_PROVIDER` (`google`,
`libretranslate`, or `disabled`, which returns an honest 503).

## Visual search ("Find similar")

| Mode | Input | Scope | Stored |
|---|---|---|---|
| From a post | perceptual hashes of that post's images or video thumbnails | matches only public posts the person can see | nothing new |
| From your own photo | an uploaded image | matches only public posts the person can see | the image is hashed in memory and **never stored** |

It runs on VYRA's servers (perceptual hashing); no image leaves for a third party. Throttled by
`visual_search` (30/hour).

## When adding a new AI capability
1. Read-only tools: scope every query to what the person can already see, and wrap any user
   content in `_untrusted`.
2. Anything that changes state is a `propose_*` tool that creates an `AuriAction`; the executor goes
   through the normal service layer.
3. Add it to this matrix, to `user_context` if it adds context, and to the privacy checklist.
