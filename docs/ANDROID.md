# Android and hardware

## Light and state

Collect events in a serialised reducer with Off, TurningOn, On, TurningOff and Failed. Separate monitoring from the light's status. Use CameraManager, choose the rear camera with FLASH_INFO_AVAILABLE and register a TorchCallback. Do not open a camera stream. Check the current status before a request. If the system light is already on, show an external owner and do not take over its timer. Tie the callback to the pending command, ignore duplicates and outdated timer jobs by session ID. Android gives no reliable owner identity, so handle external changes conservatively. End the session if the system turns off the light or the camera becomes unavailable. Do not count failed starts. If confirmation does not arrive, check the status again and show an understandable error. If turning off fails, show a warning and refer to the system's flashlight button.

Use elapsedRealtime for Session, SensorEvent.timestamp / 1,000,000 for gesture time. Reschedule when the deadline changes, verify the time before every decision. A coroutine timer can be delayed during sleep. For an active flashlight with the screen off, evaluate a time-limited PARTIAL_WAKE_LOCK with WAKE_LOCK only during the active session, with a hard cap and release in every exit path. Test the actual turn-off time. Never keep the processor awake continuously while waiting for a gesture.

## Permissions and lifecycle

- Declare the flash and accelerometer as optional features. Without a flash, Candle works. Without a motion sensor, manual control works. Request CAMERA in the visible interface for the flashlight. Offer a manual route to settings if it is permanently denied. VIBRATE only if feedback is used.
- Start with Activity mode. Stop its listeners when the view is not in use. Turn off the app's own light when the app is left and background support is off. Keep the session across configuration changes.
- Make a separate test of user-started monitoring. Check that the actual use satisfies current service types and any Google Play policy. Use foregroundServiceType specialUse with FOREGROUND_SERVICE and FOREGROUND_SERVICE_SPECIAL_USE: the app never opens a camera, and the camera type may not be started after a reboot. Go straight to the foreground with a notification. Request POST_NOTIFICATIONS where relevant and handle denial. Offer “Turn off” and “Stop monitoring”. Stopping releases the sensors, the app's own light and the timer. Since version 0.2.0, monitoring starts again after a reboot, an app update or if the system closes the process, but only if the user has it on. An explicit stop stays in force. Do not use an incorrect service type to get around restrictions.
- Check getDefaultSensor(TYPE_ACCELEROMETER,true) for a wake-up sensor. A running service does not guarantee that the processor wakes up. If there is no such sensor, show “Shakes may be missed while the screen is off”. If there is no legal or technical route to background mode, keep foreground mode and document it. Test after real sleep. Ignore delayed events older than 1 s when turning on.
- Start at about 50 Hz and also measure 25 Hz. Use the proximity sensor for the pocket guard. While it is covered, or while the status is still unknown at startup on a phone with the sensor, a double shake must not turn on the light. Since version 0.3.0, four peaks in a row that begin after 1.5 s of calm do, because a closed case looks the same as a pocket. Running is one long series and can then complete at most once. Without the sensor, show the limitation. Darkness alone must not block. Only enable the gyroscope during calibration or experiments, if necessary.
- Unregister sensors and the callback, cancel jobs and release resources on stop. Do not save raw sensor streams. Exclude the personal profile and history from backup and device transfer. No INTERNET in the distributed app.

## Primary sources for the agent

- [Sensors and background](https://developer.android.com/develop/sensors-and-location/sensors/sensors_overview)
- [Suspend mode and wake-up sensors](https://source.android.com/docs/core/interaction/sensors/suspend-mode)
- [CameraManager](https://developer.android.com/reference/android/hardware/camera2/CameraManager)
- [Service types](https://developer.android.com/develop/background-work/services/fgs/service-types)
- [Keeping the processor awake](https://developer.android.com/develop/background-work/background-tasks/awake/wakelock)
