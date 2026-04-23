# Mobile Finder APK

Clap twice or say "mobile" to ring your phone — even in silent mode!

## Features
- Double clap detection (adjustable sensitivity)
- Voice keyword detection: say "mobile", "phone", or "ring"
- Runs as a foreground service in the background
- Alarm plays on AudioStream.ALARM (bypasses silent/vibrate mode)
- Screen wakes up and shows alarm over lock screen
- Vibration + loud alarm tone
- Auto-restarts after phone reboot
- Test alarm button

## How to Build the APK

### Option 1 — Android Studio (Easiest)
1. Download and install [Android Studio](https://developer.android.com/studio)
2. Open Android Studio → "Open an existing project" → select the `MobileFinder` folder
3. Wait for Gradle sync to finish (takes 1-2 minutes first time)
4. Click **Build → Build Bundle(s)/APK(s) → Build APK(s)**
5. APK will be at: `app/build/outputs/apk/debug/app-debug.apk`
6. Transfer the APK to your phone and install it
   - You may need to enable "Install from unknown sources" in Settings → Security

### Option 2 — Command Line (if Android SDK is installed)
```bash
cd MobileFinder
chmod +x gradlew
./gradlew assembleDebug
# APK at: app/build/outputs/apk/debug/app-debug.apk
```

### Option 3 — GitHub Actions (build online, no install needed)
1. Push this project to a GitHub repository
2. Create `.github/workflows/build.yml`:
```yaml
name: Build APK
on: [push]
jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v3
      - uses: actions/setup-java@v3
        with: { java-version: '17', distribution: 'temurin' }
      - run: chmod +x gradlew && ./gradlew assembleDebug
      - uses: actions/upload-artifact@v3
        with:
          name: mobile-finder-apk
          path: app/build/outputs/apk/debug/app-debug.apk
```
3. Push → GitHub builds the APK → Download from Actions tab

## Installing on your phone
1. Enable "Install unknown apps" in Settings → Security (or Settings → Apps → Special access)
2. Copy `app-debug.apk` to your phone (USB cable, Google Drive, email, etc.)
3. Tap the APK file on your phone to install
4. Open Mobile Finder → grant permissions → it starts listening immediately

## Permissions requested
| Permission | Why |
|---|---|
| RECORD_AUDIO | Listen for claps and voice commands |
| FOREGROUND_SERVICE | Run in background |
| POST_NOTIFICATIONS | Show persistent notification |
| RECEIVE_BOOT_COMPLETED | Auto-start after reboot |
| VIBRATE | Vibrate when alarm triggers |
| WAKE_LOCK | Wake screen when alarm triggers |
| MODIFY_AUDIO_SETTINGS | Use alarm audio stream (bypasses silent mode) |

## Notes
- The alarm uses `AudioAttributes.USAGE_ALARM` which on most Android phones rings even in silent/vibrate mode (same as your morning alarm clock)
- Voice recognition requires Google Speech Services to be installed (pre-installed on most Android phones)
- Works on Android 7.0 (API 24) and above
