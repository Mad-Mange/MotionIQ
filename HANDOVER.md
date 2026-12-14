# Handover · MotionIQ 0.3.0

2026-12-14. All steps in AGENTS.md are done. Version 0.3.0 has been tried on one physical phone and was reported to work. Nothing was measured there, so gesture accuracy, battery use and accidental starts are still unproven.

## Deliverables

| | |
|---|---|
| Release APK | `MotionIQ-0.3.0.apk` under [Releases](https://github.com/Mad-Mange/MotionIQ/releases), signed and minified |
| Signing certificate, SHA-256 | `9bd12e6d17baca604437afc0a670f56b4e6b99fbe9bbeb0c2098debf008137d1` |
| Debug APK | `app\build\outputs\apk\debug\app-debug.apk` after a build of your own |

The signing key is not in Git. Updates must be signed with the same key, otherwise the app has to be uninstalled first.

## New in 0.3.0

- With the case closed, or in a pocket, four shakes in a row turn on the light. Before, nothing did. Two are still enough with the sensor uncovered, and to turn off.
- The four must begin after 1.5 s of calm. In a simulated minute of running in a pocket, the light turned on at most once and was lit for less than 3 s. Real running has not been measured.
- The personal profile does not judge the four shakes, since it has only learned double shakes.

## New in 0.2.0

- Background mode is on as soon as shake control is switched on. The app asks for the notification at the same time.
- Monitoring comes back after a reboot, an app update and if Android closes the process. **Stop monitoring** stays in force, also after a reboot.
- The service has the type `specialUse` instead of `camera`, which Android does not allow to start after a reboot.
- Anyone upgrading from 0.1.0 keeps their old setting and has to switch on **Settings → Always on in the background** once.

## Test results

| Command | Result |
|---|---|
| `gradlew.bat clean :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` | Passed |
| – `:core:test` | 107 tests, 0 failures |
| – `:app:testDebugUnitTest` | 15 tests, 0 failures |
| – `:app:lintDebug` and `:app:lintRelease` | 0 issues |
| `gradlew.bat :app:connectedDebugAndroidTest` | 10 tests, 0 failures, 0 skipped. Emulator, Android 16 (API 36). The screen must be on and unlocked, otherwise all of them fail |
| `gradlew.bat :app:assembleRelease` | Passed. Smoke tested in the emulator with the app closed and the screen off: two and four shakes with the sensor covered and uncovered, and simulated running in a pocket |

- **Mutation check:** eleven deliberate bugs were put into `core` in 0.1.0. Nine were caught right away. The other two led to `LightMachineTest` and are now caught. Eight more were put into the four-shake code in 0.3.0. Seven were caught, and the eighth cannot change the behaviour.
- **Removed test:** an instrumented test that checked that monitoring is off at first has been removed. The same thing is covered by `shake control is off at first and the sensors are idle` in `core`, and was measured in the emulator: 0 sensor connections when off, 2 when on.

## First try on a phone

2026-12-14, version 0.3.0 from Releases, on a phone with a flip case that covers the proximity sensor. The user was asked to try the points below and answered that everything works. The phone model, the Android version and results for each point were not noted.

- Four shakes with the case closed turn on the light, two turn it off.
- Two shakes with the case open turn on the light.
- Walking and running with the phone in a pocket.
- Shaking after the phone has been locked for 15 min.

## Test protocol (docs/ACCEPTANCE.md)

Emulator: Android 16, app 0.1.0, for row 13 app 0.2.0 and for row 02 app 0.3.0, **no wake-up accelerometer**, simulated sensor values. Times were read from the camera service's log, not with an external clock. Apart from rows 02 and 13, the emulator column was run on 0.1.0. Later versions have changed the background service and how the gesture detector handles a covered sensor, and the automated tests have been run again on each version.

The phone column only counts rows that were carried out as described, with noted results. The first try above is therefore only mentioned in row 02.

| ID | JUnit/Robolectric | Emulator | Phone |
|---|---|---|---|
| 01 Peak spacing | Passed | – | Not run |
| 02 Pocket guard | Passed | Passed | Reported to work with a closed case, details not noted |
| 03 Face down | Passed | Passed | **Not run, required** |
| 04 Custom time | Passed | Passed | Not run |
| 05 Smart Timeout | Passed, the whole 30 s series | Passed, 15 s with a 45 s cap: measured 45 s | Not run |
| 06 Old timer, rotation | Passed | Passed | Not run |
| 07 Denied camera, candle | Passed | Passed | **Not run, required** |
| 08 Camera conflict | Passed | Partly: camera app passed, system panel not run | **Not run, required** |
| 09 Statistics across midnight | Passed | – | Not run |
| 10 Calibration | Passed | Passed | Not run |
| 11 Stop and process death | Passed | Passed | **Not run, required** |
| 12 Locked for 15 min, 30 s timeout | – | Not run. Partial test: 15 s in forced doze measured 15 s, 30 s with the screen off measured 30 s | **Not run, required** |
| 13 Battery saver, reboot | – | Passed: reboot without opening the app, process death, update, removal from Recents and the screen off. Battery saver was run on 0.1.0 | **Not run, required** |
| 14 Pocket for 30 min, 30 gestures | – | Not run | **Not run, required** |
| 15 Battery over two nights | – | Not run | **Not run, required** |
| 16 Fallbacks and accessibility | Passed: missing flash and sensors | Partly: denied notification and 200% text passed. TalkBack not run | Not run |

## Next test on a phone

Note the model, the Android version and what **Settings → Phone hardware** shows.

1. **Basics, 5 min.** Install. Turn on and off with the button, a shake and face down. Try in a dark room without covering the sensor.
2. **Camera conflict, 2 min.** Turn on, open the camera app. Turn on again and turn off from the system panel. The app should show the right status both times.
3. **Locked screen, 20 min (12, 13).** Lock for 15 min, shake and time the 30 s. Repeat with battery saver and after rebooting the phone.
4. **Case and pocket, 30 min (02, 14).** Close the case, hold still, shake four times. Then walk and run with the phone in your pocket. Target: 0 accidental starts and at least 27 of 30 intentional ones. Change the sensitivity if it is not reached.
5. **Battery, two nights (15).** Same settings, monitoring off and on respectively.
6. **TalkBack (16).** Check that Turn off can be reached in both light modes and in the notification.

## Known limitations

- **The thresholds are barely tried.** They work for one user on one phone. All gestures in the automated tests are artificial and almost identical. That the profile passed its test in the emulator says nothing about real shakes.
- **Only Android 16 is known to have been run.** The app allows Android 8 to 15 and targets API 37, but none of them has been tested in the emulator. The version on the phone was not noted.
- **Without a wake-up motion sensor, shakes may be missed while the screen is off.** The app shows a warning about it.
- **The proximity sensor is on for as long as monitoring is on.** Some phones have a virtual proximity sensor that may only work during calls. Shakes then cannot turn on the light, but the button still works.
- **Manufacturers' battery management may stop the background service.** Android then restarts it, but some manufacturers prevent that. Choose Battery → Unrestricted in the app's settings.
- **Recalibrate** in the dialog about changed sensitivity opens the Train page. One more tap there starts the recording.
- **The statistics do not show battery change.** It cannot be measured meaningfully for short sessions.

## Decisions worth knowing

- A shake never touches a light that another app turned on. The button and the notification can turn it off.
- Vibration is off from the start.
- The interface is in English by default with a Swedish translation in `values-sv`. The original brief asked for Swedish only.
- `setTorchMode` worked without camera permission in the emulator. The app asks for it anyway, because the specification says so. If you choose “Only this time”, shakes stop working when Android takes the permission back.
- Google Play requires a justification for the service type `specialUse`. That has not been done.

## Origin

`starter/MotionCore.kt` and `tests/Smoke.kt` from the original brief are unchanged in `docs/original/` with the extension `.txt`. START_HERE.txt still mentions their old locations. The brief and the specification were translated from Swedish.
