# TubeDrive

**Back up the videos on your Android phone to your own YouTube channel as private videos, automatically.**

Videos stored on YouTube don't count against the 15 GB of free Google storage. TubeDrive watches your phone for new videos and uploads them to your channel in the background, as **private** (or unlisted) videos that only you can see.

- **No server, no middleman.** Videos go straight from your phone to YouTube. The developer never sees your videos or your login.
- **Your own Google Cloud project.** You connect TubeDrive to a free Google Cloud project that you create yourself (a one-time, ~10 minute setup that the app walks you through). That gives you your own upload quota and keeps your account in your hands.
- **Reliable background uploads.** Uploads resume where they stopped after a network drop, app close or reboot.
- **No double uploads.** Videos already on your channel are skipped, even after a reinstall or on a new phone.
- **You stay in control.** Choose which folders to back up, upload only on Wi-Fi or while charging, pause or remove any video, or share a video to TubeDrive from your gallery to upload it first.

<p align="center">
  <img src="docs/screenshots/welcome.png" width="240" alt="Welcome screen">
  <img src="docs/screenshots/home-uploading.png" width="240" alt="Home screen while uploading">
  <img src="docs/screenshots/home-caught-up.png" width="240" alt="Home screen when all videos are backed up">
</p>
<p align="center">
  <img src="docs/screenshots/choose-folders.png" width="240" alt="Choosing which folders to back up">
  <img src="docs/screenshots/notifications.png" width="240" alt="Upload notifications">
  <img src="docs/screenshots/home-dark.png" width="240" alt="Home screen in dark theme">
</p>

> **Good to know before you start**
> - YouTube re-compresses videos. You get a good watchable copy, **not the original file**, and GPS/EXIF data is lost. Don't delete originals you can't afford to lose.
> - **YouTube limits how many videos each channel can upload per day, and it can be as low as about 10.** This is set by YouTube per channel; you can't change it. Your Google project also allows about 100 uploads a day. When either limit is hit, TubeDrive pauses and continues automatically later, so a big backlog of old videos can take days or weeks.
> - Videos longer than 15 minutes need a verified YouTube account ([youtube.com/verify](https://www.youtube.com/verify)).
> - Android 8.0 or newer. There is no iPhone version.

---

## Contents

1. [Install the app](#1-install-the-app)
2. [Set up your Google Cloud project](#2-set-up-your-google-cloud-project)
3. [Using TubeDrive](#3-using-tubedrive)
4. [Troubleshooting](#4-troubleshooting)
5. [Privacy](#5-privacy)
6. [Build from source (developers)](#6-build-from-source-developers)
7. [License and credit](#7-license-and-credit)

---

## 1. Install the app

### Option A: download the APK (easiest)

1. On your phone, open the [**Releases**](https://github.com/prokawsar/tubedrive/releases) page and download the latest `TubeDrive-*.apk`.
2. Open the downloaded file. Android will ask you to allow installing apps from your browser or file manager. Allow it, then tap **Install**.
3. If Google Play Protect warns that the app is unknown, tap **More details → Install anyway**. This appears for any app that isn't from the Play Store.

### Option B: build it yourself

See [Build from source](#6-build-from-source-developers).

---

## 2. Set up your Google Cloud project

TubeDrive uploads through **your own** free Google Cloud project, so you need to create one once. The app shows each of these steps with a button that opens the right page. You can do it on the phone or on a computer.

Use the **same Google account that owns your YouTube channel** for every step.

**Step 1. Create a project**
Open [console.cloud.google.com/projectcreate](https://console.cloud.google.com/projectcreate), name it `TubeDrive`, and tap **Create**. It's free, and you don't need to add a billing account.

**Step 2. Enable the YouTube Data API**
Open the [YouTube Data API v3 page](https://console.cloud.google.com/apis/library/youtube.googleapis.com), check that **TubeDrive** is the project selected at the top, and tap **Enable**.

**Step 3. Set up Google Auth Platform**
Open [Google Auth Platform](https://console.cloud.google.com/auth/overview) and tap **Get started**:
- App name: `TubeDrive`. Support email: your Gmail.
- Audience: **External**.
- Contact information: your Gmail. Agree to the policy and tap **Create**.
- Then open **Audience**, tap **Publish app**, and **Confirm**. The status should read **In production**.

> ⚠️ **Don't skip "Publish app".** If the project stays in *Testing*, Google signs you out every 7 days and backups silently stop. You do **not** need to submit the app for verification; it's only for you.

**Step 4. Create an OAuth client**
Open [Clients](https://console.cloud.google.com/auth/clients) → **Create client**:
- Application type: **Desktop app** (not Android, not Web). Name: `TubeDrive`.
- Tap **Create**, then **Download JSON**, or keep the page open to copy the **Client ID** and **Client secret**.

**Step 5. Connect the client in the app**
In TubeDrive, paste the Client ID and secret, or tap import and choose the JSON file. They are stored encrypted on your phone only.

**Step 6. Sign in**
Tap **Sign in with Google**. Google will show **"Google hasn't verified this app"**. That's expected: it's your own project and you are its developer. Tap **Advanced → Go to TubeDrive (unsafe)**, then allow the permissions.

**Step 7. Choose what to back up**
Allow access to **all** videos when Android asks, pick the folders, choose Wi-Fi/charging options and Private or Unlisted, tick the consent box, and you're done.

---

## 3. Using TubeDrive

- **Home** shows the current upload, and how many videos are queued, backed up or failed. Tap a number to see that list.
- **Upload now** starts the queue straight away.
- **Pause / Remove** are on each video row and on the notification.
- **Share → TubeDrive** from Google Photos or any gallery puts that video at the front of the queue.
- **Settings** lets you change folders, Wi-Fi/charging rules, privacy, battery optimisation and sign out.

Your backed-up videos are in [YouTube Studio → Content](https://studio.youtube.com/), marked Private. The video title is the recording date plus the file name; the description holds the original file name, time, size, folder and device.

**Tip:** If you also use Google Photos backup, turn off *video* backup there, or your videos will still use Google storage.

---

## 4. Troubleshooting

| Problem | What to do |
|---|---|
| Browser shows an error at `http://127.0.0.1:…` after signing in | On the sign-in step, tap **"Browser showed an error at 127.0.0.1?"**, copy the full page address from the browser and paste it in. |
| "Google rejected the OAuth client" | The client must be a **Desktop app** client. Check the Client ID and secret (the secret starts with `GOCSPX-`). |
| Signed out after about a week | Your project is still in *Testing*. Go to Google Auth Platform → Audience → **Publish app**, then sign in again. |
| "This account doesn't have a channel" | Create a free channel at [youtube.com/create_channel](https://www.youtube.com/create_channel), then go back to the app. |
| Uploads paused with a limit message | A daily limit was reached: usually YouTube's per-channel upload cap (it can be about 10 videos a day), sometimes your project's API quota. Tap the info icon to see which. Uploads resume automatically. |
| Reinstalled the app or switched phones | Nothing to do. Before uploading, TubeDrive reads the videos it already put on your channel (by original file name) and skips them. |
| Uploads stop in the background | Some phones (Xiaomi, Samsung, Oppo, Huawei…) kill background apps. In **Settings → Battery**, set TubeDrive to **Unrestricted**. There's a shortcut in TubeDrive's Settings. |
| "Action needed" on the home screen | Your login was revoked or the API was disabled. Open the app and follow the message. |

Still stuck? [Open an issue](https://github.com/prokawsar/tubedrive/issues) with your phone model, Android version and the message you see. **Never post your Client secret or a screenshot that shows it.**

---

## 5. Privacy

- There is no TubeDrive server. The app talks only to Google (sign-in) and YouTube (upload).
- Your Client secret and login tokens are encrypted with an Android Keystore key and never leave the phone except to Google. App backup is disabled, so they aren't copied to other devices.
- Permissions: **read videos** (to find them), **notifications** (upload progress), **internet**, and a **foreground service** for uploads.
- Google scopes: `youtube.upload` (upload videos) and `youtube.readonly` (to show your channel name and to see which videos TubeDrive already uploaded, so it doesn't upload them twice). TubeDrive can't delete or change your existing videos.
- To disconnect: sign out in TubeDrive's Settings, and/or remove access at [myaccount.google.com/permissions](https://myaccount.google.com/permissions).

---

## 6. Build from source (developers)

### Requirements

- [Android Studio](https://developer.android.com/studio) (latest stable), or a JDK 17–25 plus the Android command-line tools.
- Android SDK Platform **API 37** and Build-Tools **36**.

### With Android Studio

1. Clone the repo:
   ```bash
   git clone https://github.com/prokawsar/tubedrive.git
   ```
2. **File → Open…** and choose the `tubedrive` folder. Studio creates `local.properties` and syncs Gradle (a few minutes the first time).
3. If asked, install the missing SDK platform from **Settings → Languages & Frameworks → Android SDK**.
4. Enable **USB debugging** on your phone (Settings → About phone → tap **Build number** 7 times, then Developer options → USB debugging), connect it, select it in the device list, and press **Run ▶**.

### From the command line

```bash
# Point Gradle at your SDK once (Android Studio does this for you)
echo "sdk.dir=$ANDROID_HOME" > local.properties

./gradlew assembleDebug        # APK in app/build/outputs/apk/debug/
./gradlew installDebug         # build and install on a connected phone
adb logcat -s UploadWorker TubeDriveAuth   # watch upload and sign-in logs
```

On macOS, if Gradle reports "Operation not permitted", the project is in a protected folder (Desktop/Documents). Give Android Studio or your terminal access under **System Settings → Privacy & Security → Files & Folders**.

### Toolchain

Gradle 9.9.1 · Android Gradle Plugin 9.5.1 (built-in Kotlin) · Kotlin 2.4.21 · KSP 2.3.14 · Jetpack Compose (BOM 2026.09.00) · compileSdk 37 / targetSdk 36 / minSdk 26 · Room · WorkManager · OkHttp. All versions are in [`gradle/libs.versions.toml`](gradle/libs.versions.toml).

### How it works

| Piece | Where |
|---|---|
| Sign-in: OAuth 2.0 + PKCE in a Custom Tab, redirected to a one-shot server on `127.0.0.1` | `data/auth/OAuthManager.kt`, `LoopbackServer.kt`, `SignInKeepAliveService.kt` |
| Encrypted credential storage (Android Keystore, AES-GCM) | `data/auth/CredentialStore.kt`, `KeystoreCipher.kt` |
| Finding new videos (MediaStore) | `data/media/MediaScanner.kt` |
| Upload queue (Room) | `data/db/Database.kt` |
| YouTube resumable upload in 8 MB chunks | `data/youtube/YouTubeApi.kt`, `Uploader.kt` |
| Background work: content trigger, hourly scan, upload worker | `work/` |
| Share target | `data/share/ShareImporter.kt`, `ui/share/ShareActivity.kt` |
| UI (Compose): setup wizard, home, lists, settings | `ui/` |

Paths are relative to `app/src/main/java/com/tubedrive/`. More design notes and decisions are in [PROGRESS.md](PROGRESS.md).

**Why "bring your own project"?** A single shared Google project would need Google's OAuth verification and a YouTube API compliance audit to get enough quota for many users. With each user's own project, quota is per person and no audit is needed. It also has to be a *Desktop app* client: an *Android* client is tied to one package name and signing key, which can only be registered in one Cloud project.

### Contributing

Issues and pull requests are welcome. Please keep the app lightweight: prefer Android platform APIs over new libraries, and open an issue before adding a dependency.

---

## 7. License and credit

TubeDrive is © 2026 **Kawsar Ahmed** and released under the [Apache License 2.0](LICENSE).

You may use, modify and share it, including in your own apps, as long as you:

- keep the copyright notice and the [NOTICE](NOTICE) file, and give credit to the original author, for example: *"Based on TubeDrive by Kawsar Ahmed (github.com/prokawsar/tubedrive)"*;
- state in the changed files that you modified them;
- don't use the TubeDrive name or author's name to suggest that your version is official or endorsed.

TubeDrive is not affiliated with or endorsed by Google or YouTube. YouTube is a trademark of Google LLC. Use it in line with the [YouTube Terms of Service](https://www.youtube.com/t/terms). The software is provided "as is", without warranty: keep your original videos until you've checked the uploads.
