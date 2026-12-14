# Test protocol

Mark each row as passed, failed or not run. Note the phone model, Android version, app version, wake-up sensor, battery saver, measured result and deviation. All rows start as not run.

| ID | Test | Expected |
|---|---|---|
| 01 | One peak, two peaks 129, 130, 650 and 651 ms apart with continuous sampling | Only 130 and 650 give a gesture. A new gesture within 1200 ms is ignored |
| 02 | Cover the sensor and shake twice, then hold still and shake four times. Then shake twice in a dark room without covering it | Two shakes are blocked while covered, four turn on the light. Two are enough when uncovered |
| 03 | Turn on, turn face down for 600 ms, lift, turn face down for 900 ms | Only the last movement turns off, even with the proximity sensor covered |
| 04 | Save 0, 5, 37, 3600 and 3601 s, restart | Only 5–3600 are accepted, the latest valid choice remains |
| 05 | 30 s with Smart Timeout, tilt at 25 s, repeat at 40, 55, 70 and 85 s | Deadline 45, 60, 75, 90, 90 s. No restart at 90 |
| 06 | Restart the light before the old deadline and rotate the screen | No old job turns off the new session |
| 07 | Deny the camera, start Candle, choose still, lock | No LED. Screen settings are restored. The session is closed |
| 08 | Open the camera, turn off from the system panel, simulate duplicate callbacks and errors | No crash, no double counting or false status |
| 09 | Two sessions of 10 and 30 s, one across midnight | Total 40 s, average 20 s, correct days. Deletion survives a restart |
| 10 | Calibrate, evaluate with new examples, undo and delete | The profile only controls turning on. No raw data or network traffic |
| 11 | Stop the service from the notification while the light is on, also test process death | Resources are released on stop. No double counting after a restart |
| 12 | Lock the phone for 15 min, try the gesture and measure the 30 s timeout with an external clock | Report hits and actual turn-off time. Target ±1 s. Show the limitation if it fails |
| 13 | Repeat 12 with battery saver, without a wake-up sensor and after a reboot | Monitoring comes back after the reboot only if the user has it on. No false promise of support |
| 14 | Walk and run with the phone in your pocket for 30 min, then make 30 double shakes in your hand | Suggested target: 0 accidental and at least 27 of 30 intentional |
| 15 | Compare two equally long nights with the same phone and settings, monitoring off and on respectively | Report the difference in percentage points per hour and any uncertainty |
| 16 | Denied notification, missing flash, missing accelerometer, large text and TalkBack | Working fallback and a reachable stop button |

Automate limits, clock, database, sensor playback and UI with test doubles. Also check 02, 03, 07, 08 and 11–15 on a physical phone. An emulator is not enough to draw conclusions about the battery or a locked screen.
