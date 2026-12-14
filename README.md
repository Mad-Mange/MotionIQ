# MotionIQ · Android

Turn on the light with the phone in your hand, without looking for a button. Shake twice to turn it on and twice more to turn it off. Everything stays on the phone: no login, ads, network traffic or microphone.

Version 0.3.0 works on a physical Android phone according to its first user, and has been tested more closely in an emulator. Battery use and accidental starts have **not been measured** yet. See [HANDOVER.md](HANDOVER.md) for test results and what remains.

## Install

Requires Android 8.0 (API 26) or later.

1. Download `MotionIQ-0.3.0.apk` from [Releases](https://github.com/Mad-Mange/MotionIQ/releases) on your phone.
2. Open the file. Android asks you to allow installs from your browser or file manager the first time.

The app is in English, and in Swedish on phones set to Swedish. If you already have a debug build installed, uninstall it first, because it is signed with a different key. That deletes its statistics and profile.

## Use

| To | Do this |
|---|---|
| Turn the light on or off | Tap the round button. Camera permission is requested the first time the flashlight turns on |
| Turn it on with a shake | Switch on **Shake control** on Home. It keeps working when the app is closed and after a reboot |
| Turn it on with the case closed | Hold the phone still for a moment, then shake **four** times in a row. Two are enough to turn it off |
| Turn it off quickly | Shake twice, or put the phone down with the screen facing down and keep it still for just under a second |
| Change the time | 15 s, 30 s, 1 min or **Custom**, 5 s to 60 min. **+15 s** extends it |
| Get more time automatically | **Settings → Smart Timeout**. Tilt the phone during the last 5 seconds. Up to three times the starting time |
| Only use shakes while the app is open | Switch off **Settings → Always on in the background**, or tap **Stop monitoring** in the notification |
| Get a soft screen light | Choose **Candle**. Uses the screen, not the flash, and needs no permission |
| Teach the app your shake | **Train**: five shakes, five everyday movements and a short test |

The proximity sensor cannot tell a closed case from a pocket. While it is covered, the pocket guard therefore asks for four shakes instead of two to turn on the light. It never affects turning off. After a reboot, shakes work once you have unlocked the phone for the first time.

Always listening uses battery. How much has not been measured yet. With the screen off, shakes only work reliably on phones with a wake-up motion sensor, see **Settings → Phone hardware**.

## Develop

| Location | Contents |
|---|---|
| `core/` | Pure Kotlin: gestures, the light's state machine, timer, statistics, calibration. No Android code |
| `app/` | Compose interface, flash, sensors, foreground service, DataStore and Room |
| `docs/` | Specification and test protocol |
| `docs/original/` | The original starter code and smoke tests, unchanged |

You need JDK 21 and the Android SDK. Open the folder in Android Studio, or build from PowerShell in the project root:

```powershell
$env:JAVA_HOME = "C:\path\to\jdk-21"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
.\gradlew.bat :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
.\gradlew.bat :app:connectedDebugAndroidTest   # needs a phone or an emulator with the screen on and unlocked
```

`:app:assembleRelease` gives an unsigned APK unless there is a `keystore.properties` in the root with `storeFile`, `storePassword` and `keyAlias`. Git ignores that file.

Pinned versions, all in `gradle/libs.versions.toml` except Gradle, which is in the wrapper:

| Component | Version |
|---|---|
| Gradle / Android Gradle Plugin | 9.8.2 / 9.4.1 |
| Kotlin / KSP | 2.4.21 / 2.3.15 |
| Compose BOM | 2026.09.00 |
| Room / DataStore | 2.8.5 / 1.3.0 |
| compileSdk, targetSdk / minSdk | 37 / 26 |
