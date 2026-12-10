# VYRA for Android

Kotlin, Jetpack Compose, Material 3, Hilt, Retrofit + Moshi, Room and DataStore, Media3 for video. Android 8.0 (API 26) and newer.
What works and what doesn't yet is in [`IMPLEMENTATION_STATUS.md`](../IMPLEMENTATION_STATUS.md).

## Run it

1. Start the backend:

   ```bash
   cd Backend
   docker compose up -d
   ```

2. Start an emulator, or connect a phone with USB debugging on. Then let it reach the backend on this computer
   (repeat after restarting the emulator or reconnecting the phone):

   ```bash
   adb reverse tcp:8000 tcp:8000
   ```

3. Open `Mobile/` in Android Studio and run the `devDebug` variant, or:

   ```bash
   cd Mobile
   ./gradlew installDevDebug
   ```

On the command line Gradle needs a JDK (21 or newer; Android Studio's own works) and `local.properties` with
`sdk.dir=/path/to/Android/sdk`, which Android Studio writes for you.

Continue with Google in `dev` builds needs `GOOGLE_OAUTH_CLIENT_IDS` in `Backend/.env` set to `vyra.devGoogleClientId`
from `gradle.properties`, and an Android OAuth client in the same Google project for your computer's debug key.

Pushes in `dev` builds come from the Android app in the "VYRA Dev" Firebase project (`vyra.devFirebase*` in
`gradle.properties`; these ids are public). The backend sends them with `PUSH_PROVIDER=fcm`, `FCM_PROJECT_ID` and
`FCM_KEY_FILE` in `Backend/.env` pointing at the service account key, which stays outside the repo. A build without
these ids has no pushes and never asks for the permission. The emulator needs a Google Play system image.

In development, emails appear in the backend's logs (`docker compose logs api worker`).

## Check a change

```bash
cd Mobile
./gradlew testDebugUnitTest :app:lintDevDebug
./gradlew :app:assembleProdRelease
```

Run them separately: lint can fail when a release build rewrites generated files at the same time.

## Builds

| Flavor | App id | Server |
|---|---|---|
| `dev` | `com.vyra.app.dev` | `vyra.devUrl` in `gradle.properties`; plain HTTP allowed for localhost only |
| `staging` | `com.vyra.app.staging` | `-Pvyra.stagingUrl=https://…/`; none yet |
| `prod` | `com.vyra.app` | `-Pvyra.prodUrl=https://…/`; none yet |

Release builds are shrunk with R8 and unsigned until there is a signing key. Keys never go in the repo.

## Modules

| Module | Holds |
|---|---|
| `build-logic` | build rules shared by every module |
| `:app` | startup, the signed-in tabs, links from emails, per-build settings |
| `:core:common` | `Outcome` and `AppError`, the `TokenStore` contract |
| `:core:designsystem` | theme, logo, shared components, error texts |
| `:core:network` | Retrofit APIs, token refresh, error parsing |
| `:core:datastore` | encrypted session, device preferences |
| `:core:database` | Room cache; schemas are exported to `schemas/` |
| `:core:data` | repositories: the only thing features talk to |
| `:core:push` | Firebase messages, the phone's notifications and their channels, what a tap opens |
| `:core:ui` | posts, the video player, people rows, paged lists and dates, shared by features |
| `:feature:auri`, `:auth`, `:chat`, `:communities`, `:create`, `:explore`, `:live`, `:home`, `:missions`, `:notifications`, `:opportunities`, `:posts`, `:profile`, `:reels`, `:safety`, `:settings`, `:stories` | screens and their view models |

New features get their own module when they're built, following the list in the roadmap.

## Decisions

- **The server decides.** The app checks forms only to help people type; every rule is enforced by the API.
- **Tokens** are encrypted with a key in the Android Keystore and never logged or backed up. Refresh tokens work
  once, so refreshes run one at a time. Only a refusal from the server signs someone out; being offline doesn't.
- **One copy of each post** in Room, shared by every list, so a like shows everywhere at once. Lists a person may no
  longer see are removed from the phone, and logging out removes everything.
- **Next pages** are requested by path only, so the token never goes to another server.
- **Photos** come from the system picker, which needs no permission, and are resized and sent without their metadata.
- **Reels are posts**, so they share the same copy in Room and the same likes, saves and blocking.
- **The list of stories is never saved** on the phone: stories end after a day and can be taken back, so the server is
  asked every time.
- **Chats are never saved** on the phone, only kept in memory, and chat photos and videos skip the disk caches. Logging
  out forgets them.
- **Messages are sent over REST**; the WebSocket only brings news. It runs while the app is visible, and every new
  connection reloads the lists and the open chat, so nothing is missed. Each message has an id made on the phone, so
  trying again never sends it twice.
- **The token goes only to our own server**, also when loading chat photos and videos, and never along a redirect.
- **Video players** exist only while their screen is visible, and prefer the 720p version. Watched videos are kept in a
  cache of up to 200 MB. Logging out clears it, and the photo cache too.
- **Story timing** doesn't use animations, which end at once on phones with animations turned off. With TalkBack on,
  photo stories wait for the person.
- **Texts** are merged by name across modules, so one name may only ever mean one text. A test checks it.
- **Network logs** in debug builds show the method, address and status, never headers or bodies.
- **`singleTop`** for the only activity, so a link from an email opens in the running app.
- **Kotlin stays on 2.4** until Hilt can read Kotlin 2.5, and **KSP runs without incremental mode** because of a bug.
  Both are noted where they're set.
- **targetSdk 36, compileSdk 37.1:** the newest Compose needs 37.1 to compile. Moving the target to 37 changes how the
  app behaves, so it's a separate, tested step.
- **Pushes carry data, and the app writes the notification**, in its own language, and only for whoever is signed in
  (ADR-048 in `Backend/docs/ARCHITECTURE.md`). They never carry what someone wrote; the app fetches that. Nothing
  shows while the app is open: chats arrive live and the bell's count goes up.
- **AURI streams over server-sent events** on the signed-in client, so an expired token is refreshed before the reply
  starts. Stop closes the connection, and the server keeps what was written as "stopped". Drafts are only shown and
  confirmed here: the app never acts for AURI, and the server does each draft with the person's own permissions.
