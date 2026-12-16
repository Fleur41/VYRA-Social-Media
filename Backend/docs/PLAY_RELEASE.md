# Releasing VYRA on Google Play

The order to do things in, what to type into each Play Console page, and what's already done. The data-safety answers
and the permission list live in [`PLAY_DATA_SAFETY.md`](PLAY_DATA_SAFETY.md); signing steps are in
[`Mobile/README.md`](../../Mobile/README.md). Nothing here is legal advice.

## Already done (2026-12-16)

- The production release builds as an app bundle (`./gradlew :app:bundleProdRelease`, about 38 MB; a phone
  downloads only its own processor's part, roughly 20–25 MB installed on a modern phone).
- Release builds are shrunk with R8, and the shrunk app was run end to end against the local server: sign-in, feed,
  reels, stories, chat threads, AURI, search, profile and notifications, with no crashes or parsing errors. To repeat
  that check after big changes: `./gradlew :app:installDevMinified` (release shrinking, debug key, local server).
- Target SDK 36, minimum Android 8.0 (API 26).
- Permissions are only what features need, each asked for at the moment it's used; storage permissions only on
  Android 9 and older. Full list in `PLAY_DATA_SAFETY.md`.
- In-app account deletion (Settings → Delete account) and a web deletion page (`/account/delete/`).
- Reporting and blocking everywhere people can post or write, including AURI replies.

## What only you can do

1. **Developer account.** Create one at play.google.com/console (one-time fee). A personal account must run a
   closed test with at least 12 testers for 14 days before production access; an organisation account doesn't.
2. **Upload key.** Make it once, keep two copies outside the repository (steps in `Mobile/README.md`).
3. **Production server** with HTTPS, so the prod build has an address (`-Pvyra.prodUrl=https://…/`).
4. **Public pages:** the privacy policy, the terms and the account-deletion page on the production domain,
   and a real support email inbox.
5. **A reviewer account** on the production server (see *App access*).

## Play Console, page by page

### Create the app
- App name: **VYRA** · Default language: English (United States) · App, not game · Free.

### Store listing (English)

**App name** (30 max): `VYRA`

**Short description** (80 max):
`Share moments, chat and call friends, and find your people, with AURI to help.`

**Full description** (4000 max):

```
VYRA is a social app for sharing what matters to you and staying close to the people you care about.

SHARE
• Post photos and carousels, and short videos as reels, with music and captions
• Stories that last a day, and highlights that stay on your profile
• Tag friends, add a place, and choose who sees each post

CONNECT
• Chat one to one or in groups, with photos, videos, voice notes and files
• Free voice and video calls
• Reactions, replies and "seen", the way you expect
• Communities around a topic, a place or a craft
• Go live, or watch people you follow live

DISCOVER
• Explore posts and reels picked for you, trending now, or by topic
• Search people, hashtags and posts
• Opportunities: collaborations, events, learning and volunteering near you

AURI, YOUR AI COMPANION (18+)
• Ideas for your next post, caption help and trending topics
• Small missions to grow your skills, with badges and points
• AURI never posts or sends anything without your OK, and its replies are clearly marked as AI

YOUR SPACE, YOUR RULES
• Private accounts, close friends and hidden stories
• Block, restrict, mute and report anything, anywhere
• Teen accounts are private by default and only get messages from people they follow
• Translate posts and comments, in English and Swahili
• Download your data, or delete your account in Settings at any time

Your world. Your people. Your vibe.
```

### Store listing (Swahili, `sw`)

**Short description:**
`Shiriki matukio, piga gumzo na simu na marafiki, na upate watu wako, AURI ikisaidia.`

**Full description:**

```
VYRA ni programu ya kijamii ya kushiriki mambo yaliyo muhimu kwako na kukaa karibu na watu unaowajali.

SHIRIKI
• Chapisha picha na mfululizo wa picha, na video fupi kama reels, zenye muziki na maelezo
• Hadithi zinazodumu siku moja, na vivutio vinavyobaki kwenye wasifu wako
• Tambulisha marafiki, ongeza mahali, na uchague nani anaona kila chapisho

UNGANA
• Piga gumzo na mtu mmoja au kwa vikundi, kwa picha, video, jumbe za sauti na faili
• Simu za sauti na video bila malipo
• Hisia, majibu na "imeonekana", kama unavyotarajia
• Jumuiya kuhusu mada, mahali au ufundi
• Rusha moja kwa moja, au tazama unaowafuata wakirusha

GUNDUA
• Chunguza machapisho na reels zilizochaguliwa kwa ajili yako, zinazovuma sasa, au kwa mada
• Tafuta watu, lebo na machapisho
• Fursa: ushirikiano, matukio, mafunzo na kujitolea karibu nawe

AURI, MWENZI WAKO WA AI (18+)
• Mawazo ya chapisho lako lijalo, msaada wa maelezo na mada zinazovuma
• Changamoto ndogo za kukuza ujuzi wako, zenye beji na pointi
• AURI haichapishi wala kutuma chochote bila idhini yako, na majibu yake yanaonyeshwa wazi kuwa ni ya AI

NAFASI YAKO, SHERIA ZAKO
• Akaunti za faragha, marafiki wa karibu na hadithi zilizofichwa
• Zuia, punguza, nyamazisha na ripoti chochote, popote
• Akaunti za vijana ni za faragha kwa chaguo-msingi na hupokea jumbe tu kutoka kwa wanaowafuata
• Tafsiri machapisho na maoni, kwa Kiingereza na Kiswahili
• Pakua data yako, au futa akaunti yako katika Mipangilio wakati wowote

Dunia yako. Watu wako. Mtindo wako.
```

Check the Swahili with a native speaker before publishing.

**Graphics:**
- App icon 512 × 512 PNG: export the launcher icon (`Mobile/app/src/main/res/drawable/ic_launcher_foreground.xml` on
  the app's background colour) at 512 px.
- Feature graphic 1024 × 500: the V mark and "VYRA" with the tagline, on the dark gradient.
- Phone screenshots: 4–8, 1080 × 1920 or larger, 9:16. Suggested order: Home feed, Reels, Chat thread,
  a video call, Explore, Profile, AURI, Communities. Use real-looking demo content you own the rights to.

**Category:** Social · **Tags:** social networking, messaging, video sharing · **Contact:** support email, website,
privacy policy URL.

### App content

| Page | Answer |
|---|---|
| Privacy policy | The production URL of the privacy policy |
| App access | "All or some functionality is restricted": give the reviewer account's login and password, and say AURI needs an account aged 18+ (make the reviewer account an adult) |
| Ads | No ads |
| Content rating (IARC) | Category: Social / communication. Users can interact and exchange content: Yes. Shares location with other users: No (only place names people type). Unrestricted internet access: No. Digital purchases: No. User-generated content is moderated with reporting and blocking: Yes. Live video: Yes. |
| Target audience | 13–15, 16–17 and 18+. Not designed for children. Describe the teen safeguards (private by default, messages only from people they follow, live from 16, AURI from 18) |
| News app | No |
| Data safety | From `PLAY_DATA_SAFETY.md` |
| Government app | No |
| Financial features | None |
| Health | None |
| Foreground service permissions | Phone call, Microphone, Camera: "Voice and video calls between users continue with the screen off or while using another app; an ongoing notification shows the call and ends it." Add the short video (see `PLAY_DATA_SAFETY.md`) |
| Full-screen intent | Calling: incoming VYRA calls ring full screen |
| Account deletion | In app: Settings → Delete account. Web: `https://<api domain>/account/delete/` |

### Testing, then production

1. **Internal testing:** upload the bundle, add yourself and a few testers by email, install from the Play link,
   and go through sign-up, a post, a reel, a chat, a call between two phones, and notifications with the app closed.
2. **Closed testing** (12+ testers for 14 days with a personal account), fixing what they find; raise
   `-Pvyra.versionCode` for every upload.
3. **Production:** staged rollout, starting small (for example 10%), watching crash reports in Play's Android vitals.
