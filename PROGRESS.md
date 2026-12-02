# TubeDrive: progress and handoff

Read this first when picking the project up again. Setup and run instructions are in [README.md](README.md).

## What it is
An Android app that automatically uploads new phone videos to the user's **own YouTube channel as private videos**, so they don't use the 15 GB of free Google storage. Each user connects it to **their own Google Cloud project** ("bring your own project"). There is no server.

## Where things stand (2026-11-19)
- [x] Full app written: setup wizard, OAuth, MediaStore scanner, resumable uploader, WorkManager workers, home, settings.
- [x] Toolchain upgraded to the latest stable versions (see Toolchain below). The original Gradle 8.11 couldn't run on Android Studio's bundled JDK 25.
- [x] The user built and ran the app in Android Studio (first version of the UI).
- [x] UI rebuilt to match the design canvas, with animations added. **Not compiled yet**: it was written after the first successful run.
- [x] Redesigned UI compiles (`./gradlew :app:assembleDebug` with Android Studio's JBR as JAVA_HOME).
- [x] First real-phone sign-in (2026-11-23): Google's consent worked, but the browser then couldn't open `http://127.0.0.1:<port>`. Likely cause: Android freezes or kills the app once the Custom Tab covers it, so the loopback server can't answer. Fixes: `SignInKeepAliveService` (a short foreground service while signing in), a loopback server that handles connections concurrently and logs to Logcat tag `TubeDriveAuth`, and a "paste the browser address" fallback on the sign-in step.
- [x] Sign-in and uploads confirmed working on the user's phone (2026-11-23).
- [x] UX round 2 (2026-11-23, builds; **not yet tested on the phone**):
  - Per-video Pause/Resume and Remove (row icons, plus on the Home status card for the current upload). Pausing or removing the uploading video cancels its HTTP call within about a second; the resumable session is kept. Removing shows a 6-second "Undo" bar.
  - Tapping the Queued / Backed up / Failed stats opens a list screen for that group (`VideoListScreen`).
  - Share target: "Share → TubeDrive" from any gallery (`ShareActivity`, video/* SEND and SEND_MULTIPLE).
  - Same-name rule: a video whose file name is already on YouTube isn't uploaded again. It's marked DONE with `duplicateOf` set and shown as "Already uploaded" with a note.
- [x] Shared videos jump the queue (2026-11-25, builds; **not yet tested on the phone**): a video shared to TubeDrive uploads before everything else, in the order shared, once the current upload finishes. New `sharedAt` column (DB **v3**, migration `MIGRATION_2_3`). Sharing a video that was already queued moves it to the front too.
- [x] Video thumbnails and preview (2026-11-25, builds; **not yet tested on the phone**): rows show a real thumbnail; tapping it opens a full-screen preview in the built-in `VideoView` player. No new libraries (the user wants the app kept lightweight). Code: `ui/home/VideoPreview.kt`.
- [x] Limit messages (2026-11-25): the notification and Home card say when uploads resume ("tomorrow around 10:25"); an info icon on the Home card explains which limit it was. Seen on the phone: after 9 uploads in a day YouTube returned `uploadLimitExceeded`, the **per-channel** daily upload cap, not the project's API quota. The channel is already phone-verified, so the cap is just YouTube's daily limit for it.
- [x] Signed release build (2026-12-02): `keystore.properties` (untracked) points at `~/.tubedrive-signing/tubedrive-release.jks`; without it release builds are unsigned. Repo made public under Apache 2.0 + NOTICE. Draft GitHub release v0.1.0.
- [x] No re-uploads after a reinstall (2026-12-02, builds; **not yet tested on the phone**): the user reinstalled and old videos started uploading again, because the same-name check only used the local DB. Now `UploadWorker` first reads the channel's uploads playlist (`YouTubeApi.listTubeDriveUploads`, the "Original file:" line of each description, 1 quota unit per 50 videos) into the `youtube_uploads` table (DB **v4**, `MIGRATION_3_4`), marks matching queued videos DONE, and checks each item before uploading. Re-read once a day; on a fresh install uploads wait until the first read succeeds. Limit wording now mentions the per-channel cap (~10/day on the user's channel); the Home "Today" stat no longer shows "/ ~100".
- [ ] **Next: test those on the phone** (see the test list in the last session's summary). DB is now v4 (v2 added `manual` and `duplicateOf`, v3 adds `sharedAt`, v4 adds the `youtube_uploads` table).
- [ ] End-to-end upload test: record a short video, tap Upload now, check YouTube Studio.
- [ ] Resume test: turn Wi-Fi off mid-upload, then back on. The upload should continue, not restart.
- [ ] Background test: record a video with the app closed. It should upload within minutes once Wi-Fi/charging conditions are met.

## Key decisions and why
- **Android first, native Kotlin + Jetpack Compose.** The app is mostly background work, which native code handles most reliably. iOS background limits would make it best-effort.
- **"Bring your own project"** instead of one shared public app. A shared public app would need Google's OAuth verification plus a YouTube API compliance audit to get more quota, and could be refused.
- **"Desktop app" OAuth client, not an "Android" one.** An Android client is tied to package name + signing SHA-1, and that pair can be registered in only one Cloud project, so it can't work when every user has their own project.
- **Login flow:** authorization code + PKCE, opened in a Chrome Custom Tab, with Google redirecting to a one-shot server on `127.0.0.1` inside the app. The "Return to TubeDrive" link uses the `intent://auth-done` / `tubedrive://auth-done` deep link.
- **The user's project must be published "In production".** Unverified is fine for personal use. In "Testing" mode, refresh tokens expire after 7 days. The setup wizard warns about this.
- **Scopes:** `youtube.upload` and `youtube.readonly` (readonly to show the channel name and to list the channel's uploads for duplicate detection). Playlists were left out because they would need the broader `youtube` scope.
- **Quota:** `videos.insert` has its own bucket of about 100 uploads/day per project. Quota resets at midnight Pacific time: on `quotaExceeded` uploads pause until then, and on `uploadLimitExceeded` they pause for 24 h.
- **YouTube API policy compliance:**
  - Explicit consent checkbox before automatic uploads.
  - Privacy is a user setting (Private/Unlisted).
  - No "restore/download from YouTube" feature: policy forbids storing copies of YouTube content.
  - Don't market the app as "free unlimited storage".
- **Privacy:** no server. Tokens are encrypted with an Android Keystore AES-GCM key, and app backup/transfer is disabled.

## Code map (`app/src/main/java/com/tubedrive/`)
| Area | Files |
|---|---|
| DI container | `AppGraph.kt`, `TubeDriveApp.kt` (creates notification channels, syncs WorkManager on start) |
| Auth | `data/auth/OAuthManager.kt` (PKCE, token exchange and refresh, revoke), `LoopbackServer.kt` (127.0.0.1 redirect server and the success HTML page), `CredentialStore.kt` + `KeystoreCipher.kt`, `ClientConfigParser.kt` |
| Errors | `data/Errors.kt`. Plain `IOException` = transient → retry. `QuotaExceeded` → pause. `AccountActionRequired` / `AuthFlow` → stop and notify. `PermanentUpload` → mark item failed. `FileGone` → mark skipped |
| Queue DB | `data/db/Database.kt`: Room `videos` table (v3), statuses PENDING/UPLOADING/DONE/FAILED/SKIPPED plus user PAUSED/REMOVED (REMOVED rows stay hidden so scans don't re-queue them). Stores the resumable session URI and byte offset. `manual` = added via share (exempt from folder rules); `sharedAt` = share time, which puts it at the front of `nextToUpload`. `duplicateOf` = same file name already uploaded. `VideoFilter` = the Home lists. Status updates from the worker only apply while the row is UPLOADING, so user pauses/removals win races |
| Share | `data/share/ShareImporter.kt`: matches shared URIs to MediaStore (by id, else name+size) so no copy is needed. Otherwise copies into `noBackupFilesDir/shared/` while the share grant lasts; copies are deleted after upload or by `cleanupCopies()`. Copied rows have negative `mediaId` |
| Media | `data/media/MediaScanner.kt`: MediaStore queries, folder list, the "N videos, about X GB" summary, Android 14 partial-access detection |
| Upload | `data/youtube/YouTubeApi.kt` (resumable REST over OkHttp), `Uploader.kt` (8 MB chunks, progress saved after each chunk, title/description/recordingDate) |
| Settings | `data/settings/SettingsStore.kt` (DataStore) |
| Background | `work/WorkScheduler.kt` (content-URI trigger, hourly scan, upload, resume-after-limit), `ScanWorker.kt`, `UploadWorker.kt` (foreground service when Android allows it), `Notifications.kt`, `NotificationActionReceiver.kt` (the Pause button) |
| UI | `ui/MainActivity.kt` (animated root: Setup / Home / Settings), `MainViewModel.kt`, `ui/setup/SetupScreen.kt` (8 steps, animated), `ui/home/HomeScreen.kt`, `ui/home/VideoUi.kt` (VideoRow with actions, UndoBar), `ui/home/VideoPreview.kt` (thumbnail loader + cache, full-screen preview), `ui/home/VideoListScreen.kt`, `ui/share/ShareActivity.kt` (share dialog + ShareViewModel), `ui/settings/SettingsScreen.kt`, `ui/Components.kt` (Banner, buttons, rows, Bar, TdType, `rich()` for `**bold**`) |
| Theme | `ui/theme/Theme.kt`: design tokens via `Td.c.<token>` (bg, s1–s4, on, onv, ol, olv, p, pc, ok, okc, wn, wnc, er, erc…), light and dark. `TdIcons.kt`: the design's stroke icons |

## Design source
- The design lives in the claude.ai Design artifact **"TubeDrive"**: https://claude.ai/artifact/DDTMBFzPYhh5Jzo9XPsCNr
- Artboards: app icon, Setup 1–8 plus their states, Home (6 states plus empty), Settings plus reset dialog, browser page, notifications, dark theme.
- The colour tokens in `Theme.kt` are copied exactly from it.
- Known deviations from the design:
  - The themed monochrome icon draws the frame as an outline instead of cutting the arrow out of it.

## Toolchain
Gradle 9.9.1 · AGP 9.5.1 (built-in Kotlin, so no `kotlin-android` plugin; the root `build.gradle.kts` pins KGP through `buildscript`) · Kotlin 2.4.21 · KSP 2.3.14 · Compose BOM 2026.09.00 · compileSdk 37 / targetSdk 36 / minSdk 26 · Room 2.8.5 · WorkManager 2.12.0 · OkHttp 5.5.1. All versions are in `gradle/libs.versions.toml`. The user builds in Android Studio with its bundled JBR 25 and installs the SDK themselves.

The project is in `~/Desktop/Work` (a macOS-protected folder). If Gradle reports "Operation not permitted", give Android Studio Desktop access under System Settings → Privacy & Security → Files & Folders.

## Open risks
1. **Loopback sign-in from a phone.** Google may block "Desktop app" loopback redirects coming from a mobile browser. If it does, try the OAuth **device flow** ("TVs and Limited Input devices" client; the user enters a code at google.com/device), after checking that it allows a scope that permits uploads.
2. **Background limits.** On Android 12+, a foreground service can't always start from the background. The worker then runs in roughly 10-minute job windows and resumes on the next run. Android 15+ also caps data-sync work at 6 h/day. Aggressive OEM battery savers may need TubeDrive set to "Unrestricted" (there's a button for this in Settings).
3. **Quality and metadata loss.** YouTube re-encodes uploads (shown in the welcome screen's "Good to know" card). GPS/EXIF data is lost; the original filename, capture time and device go into the video description instead.

## Ideas for later
- Optional monthly playlists (needs the `youtube` scope).
- "Free up space": delete local copies after a confirmed upload (risky, opt-in only).
- iOS version.
- A public Play Store release would need OAuth verification plus the YouTube API compliance audit. The bring-your-own-project mode stays as the fallback.
