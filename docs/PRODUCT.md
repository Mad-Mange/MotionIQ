# Product and interface

## Start

Dark background #10141C, text #F3F6FB, mint #68E5C0 for active status, warm amber #FFC477 for the candle mode. Show status with text and a symbol. Touch targets of at least 48 dp, TalkBack and support for larger text. Show a short introduction with the button “Try a shake” and the option to skip calibration.

Bottom bar with Home, Train, Statistics and Settings. At the top of Home, show “Shake control off / ready / limited”, then a large round on/off button with the time left in the middle and below it the mode selector Flashlight / Candle. Show 15 s, 30 s, 1 min and Custom as quick choices. Show “+15 s” while the light is on and within the time limit. The “Turn off” button must always be easy to reach. Screen rotation must not restart the timer.

## Rules

- Default 30 seconds. Custom time in minutes and seconds, 5–3600 s in total. Show validation errors and only save a valid value. Changes apply the next time the light is turned on. All settings survive a restart.
- Two clear motion peaks turn on the light. The next double shake turns it off. Default sensitivity normal, suggested thresholds low 15, normal 11 and high 8 m/s² above gravity. Optional short vibration only once the light has really changed. Shake control is off until the user enables it.
- Flip to Off is on from the start. Resting steadily face down for 800 ms turns off both modes. Require that the phone has been out of that position since the light was turned on. A brief turn while moving is not enough. With the proximity sensor covered, four shakes are needed to turn on. The pocket guard and AI must never block turning off. When shaking to turn off, therefore feed the detector with pocket=false.
- Smart Timeout is optional and initially off. When at most 5 s remain, deliberate use gives 15 s extra. The first version counts a new tilt of at least 25 degrees held steady for 400 ms after at least 1 s of steady grip. Compute the angle between normalised gravity vectors with a clamped dot product. Require an uncovered proximity sensor if there is one. Ignore repetitive steps, shaking, face down and the flicker itself. Reset the reference after every accepted movement. Show the next end time. The cap is three times the starting time, at most 60 min. Manual +15 s also follows the cap and requires a separate method in Session. An expired session must never be revived.
- When events coincide, turning off and expired time take precedence. Use up the gesture so that it does not turn the light on again. Changing mode turns off first, the user then starts the other mode.

## Candle Mode

Only on a visible screen. Show a warm, soft radial gradient on a dimmed background, two slow irregular intensity curves and sliders for warmth, brightness and flicker. Offer a completely still light. Avoid fast flashing. Show the controls on tap and keep a visible turn-off button. Use the window's brightness and keepScreenOn only while the mode is active. Restore on exit, on screen lock or when the app is left. No camera permission is needed here. Never open the screen automatically from the locked state. In the background, only a selected flashlight mode may respond.

## Statistics

Show today, 7 days, 30 days and total. Show the number of starts, total time lit, average time, shake versus button, reasons for turning off, number of automatic extensions and separate figures per mode. A chart per day with accessible text. Show an empty state before first use. Allow deletion with confirmation.

One row per confirmed session with UUID, start UTC, local zone, mode, start source, starting timeout, extensions, duration in ms and end reason. Use monotonic time for length and spread time lit over local days at midnight. Starts are counted at the start. Update exactly once at the end. Mark unfinished rows as interrupted with unknown length after process death. Exclude unknown lengths from the average and the sum. Show battery change only as a measured change for the whole phone, if it can be measured meaningfully. Do not make up the light's energy use.
