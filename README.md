# TubeDrive

An Android app that automatically backs up the videos on your phone to **your own YouTube channel as private videos**, so they don't count against the 15 GB of free Google storage.

Each user connects the app to **their own Google Cloud project** ("bring your own project"). That gives every user their own YouTube API quota of about 100 uploads a day, and it means no Google app verification or quota audit is needed. There is no TubeDrive server: videos go straight from the phone to YouTube.

---

## 1. Install the tools (macOS)

### Option A: Android Studio (recommended)

1. Install Android Studio:
   ```bash
   brew install --cask android-studio
   ```
   (or download it from https://developer.android.com/studio)
2. Open Android Studio and finish the **Setup Wizard** with the *Standard* install. This downloads the Android SDK, platform-tools (adb) and an emulator.
3. Open **Settings → Languages & Frameworks → Android SDK**:
   - **SDK Platforms** tab: tick **API 37** (the project compiles against it).
   - **SDK Tools** tab: make sure **Android SDK Build-Tools 36**, **Android SDK Platform-Tools** and **Android SDK Command-line Tools** are ticked. Apply.
4. **File → Open…** and choose `~/Desktop/Work/TubeDrive`. Studio creates `local.properties` and runs the Gradle sync, which downloads Gradle 9.9.1 and the dependencies (a few minutes the first time).
5. The bundled JDK (JBR 25) works. Gradle 9.9 runs on JDK 17–25.

### Option B: command line only

```bash
brew install --cask temurin@21                # any JDK 17–25 works
brew install --cask android-commandlinetools
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools
export PATH="$ANDROID_HOME/platform-tools:$PATH"
sdkmanager --licenses
sdkmanager "platform-tools" "platforms;android-37" "build-tools;36.0.0"
echo "sdk.dir=$ANDROID_HOME" > ~/Desktop/Work/TubeDrive/local.properties
```

Add the two `export` lines to `~/.zshrc` to make them permanent.

## 2. Run it on your phone

1. On the phone, open **Settings → About phone** and tap **Build number** 7 times to unlock Developer options.
2. Open **Settings → System → Developer options** and turn on **USB debugging**.
3. Connect the phone by USB and accept the "Allow USB debugging?" prompt.
4. Then either:
   - **Android Studio:** select your phone in the device dropdown and press **Run ▶**, or
   - **CLI:**
     ```bash
     cd ~/Desktop/Work/TubeDrive
     ./gradlew installDebug          # builds and installs on the connected phone
     adb logcat -s UploadWorker      # watch the upload logs
     ```

## 3. First-run setup (inside the app)

The app walks you through this. In short:

1. Create a Google Cloud project at console.cloud.google.com.
2. Enable **YouTube Data API v3**.
3. In **Google Auth Platform**: Get started, Audience = **External**, then **Publish app** so the status reads "In production". If you skip this, the login expires every 7 days.
4. **Clients → Create client → Desktop app**. Paste the Client ID and secret into the app, or import the downloaded JSON file.
5. Sign in. Google shows "hasn't verified this app": tap **Advanced → Go to TubeDrive (unsafe)**, then allow the permissions.
6. Choose folders, Wi-Fi/charging options and visibility, give consent, and the backup starts.

## 4. What to test first

1. **Sign-in.** This is the riskiest part: the "Desktop app" loopback login used from a phone. If it fails, note the exact error Google shows.
2. Record a short video, open the app and tap **Upload now**. It should appear in YouTube Studio as private.
3. Turn Wi-Fi off in the middle of an upload, then turn it back on. The upload should resume, not restart.
4. Record a video while the app is closed. It should upload within a few minutes when the constraints are met.

---

## Toolchain

Gradle 9.9.1 · Android Gradle Plugin 9.5.1 (built-in Kotlin, so no `kotlin-android` plugin) · Kotlin 2.4.21 · KSP 2.3.14 · Compose BOM 2026.09.00 · compileSdk 37 / targetSdk 36 / minSdk 26 · Room 2.8.5 · WorkManager 2.12.0 · OkHttp 5.5.1. Versions live in `gradle/libs.versions.toml`.

## How it works

| Piece | File |
|---|---|
| OAuth (PKCE plus a loopback server on 127.0.0.1) | `data/auth/OAuthManager.kt`, `LoopbackServer.kt` |
| Encrypted credential storage (Android Keystore) | `data/auth/CredentialStore.kt`, `KeystoreCipher.kt` |
| Finding new videos (MediaStore) | `data/media/MediaScanner.kt` |
| Upload queue (Room) | `data/db/Database.kt` |
| YouTube API with resumable 8 MB chunks | `data/youtube/YouTubeApi.kt`, `Uploader.kt` |
| Background work: content trigger, hourly scan, upload worker | `work/WorkScheduler.kt`, `ScanWorker.kt`, `UploadWorker.kt` |
| UI: setup wizard, home, settings | `ui/` |

- **Detecting new videos:** a WorkManager content-URI trigger fires when the video library changes, and an hourly scan catches anything the trigger missed.
- **Uploads:** one video at a time, oldest first. After every chunk the app saves the resumable session URL and the byte offset, so uploads survive network drops, app kills and reboots.
- **Limits:** when YouTube returns `quotaExceeded`, uploads pause until midnight Pacific time and then resume automatically. For `uploadLimitExceeded` they pause for 24 hours.
- **Account problems** (revoked login, API not enabled, no channel): uploads stop, the app shows a notification, and the home screen shows "Action needed".
- **Metadata:** title = capture date + filename. The description holds the original filename, recording time, size, folder and device. `recordingDetails.recordingDate` is set.
- **Scopes:** `youtube.upload` and `youtube.readonly` (the latter only to show the channel name).

## Known limits

- YouTube re-encodes videos, so the copy is not the original file. GPS and EXIF data are lost.
- Videos over 15 minutes need a verified YouTube account (youtube.com/verify).
- On Android 12+, an upload started while the app is in the background can't always run as a foreground service. It then works in roughly 10-minute windows and continues on the next run. Opening the app speeds things up.
- On Android 15+, background data-sync work is capped at 6 hours per day.
- Android only for now.
