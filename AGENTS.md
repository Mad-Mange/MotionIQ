# MotionIQ – implementation brief

The goal is to be able to turn on the light with the phone in your hand, without looking for a button. Prioritise that it can always be turned off, that it rarely turns on by accident and that idle power draw is low.

## Carry out in this order

1. Check the JDK, SDK, adb and existing files. Create an Android Studio project in the root with Kotlin, Compose Material 3, Gradle Kotlin DSL and wrapper. Choose compatible stable versions, pin them and document them. Suggested minSdk 26, current stable target and compile SDK, applicationId se.motioniq. Keep all interface text in string resources, English by default with a Swedish translation. No login, ads, cloud traffic or microphone.
2. Create a pure Kotlin module :core and the Android module :app. Move the starter code to core and port the smoke tests to named JUnit tests. Avoid duplicate implementations. Inject the clock, sensor stream, light control and storage so that tests work without hardware. Use StateFlow and ViewModel.
3. First build the manual light, synchronised hardware status, timer and home screen. Then connect shaking, pocket guard, Flip to Off and Smart Timeout. Test the foreground before the locked screen. Keep background mode separate and optional.
4. Implement the Candle light mode, local statistics, calibration and validation according to the specification. Use DataStore for settings and profile, Room for sessions. Include recovery and database tests.
5. On Windows, run gradlew.bat :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug, or the equivalent ./gradlew on Linux. Run :app:connectedDebugAndroidTest if a test device is available. Fix errors and repeat. Put SDK paths, build output and signing keys in .gitignore. Keep the wrapper in Git.
6. Update the README with installation and usage. Create HANDOVER.md with changed files, commands, test results, APK path, known limitations and the next test on a phone. Where hardware is missing, mark the affected test cases as not run. Continue with everything that can be verified locally. Do not publish anything externally.

## Scope

Home Assistant, clap detection, SOS, Morse code and other gesture commands are not part of the first version. No model training in the cloud. A neural network is a later experiment if test data justifies it.
