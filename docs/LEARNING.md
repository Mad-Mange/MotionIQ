# Learn My Shake · on-device learning

## What the model does

The basic detector finds candidates. The personal model decides whether a candidate resembles the owner's intentional gesture. It is only used for turning on. Standard mode works without a profile. Calibration does not automatically affect the chosen sensitivity.

1. Show a practice screen with progress 1/5 and a short animated instruction. Let the user make five separate double shakes. Do not turn on the light while recording. Require two accepted peaks and enough data. Offer another attempt if the signal is too weak.
2. Collect at least five separate negative examples with the user's knowledge, for example normal walking, picking up the phone, sitting down, putting it on the table and movement in the pocket. Show why these are needed. Preferably use hard examples that the basic detector also reacts to.
3. Keep a ring buffer in memory. Use a 1 s window that ends at the second peak for positive examples and at the candidate or end mark for negative ones. Require at least 20 samples and no gaps above 200 ms. Use the same code for calibration and live use. Reject incomplete windows in personal mode. Tell the user about warm-up after starting.
4. Compute a = abs(norm(accelerometer) − 9.81). The vector for PersonalShake is, in order, max(a)/30, RMS(a)/12, time between peaks in ms/650 and the share of samples with a above 8. Clamp each value to 0–1. With fewer than two peaks, set the interval to 0. Extend GestureDetector so that the times of the peaks come with the event. Test that the same recording gives the same vector through both code paths.
5. Compute a mean vector per class. Accept only if the distance to the positive one is at most 0.7 and at least slightly more than 0.10 shorter than to the negative one. The starting values are hypotheses. Store only vectors, version number, sensor type and settings locally. A new sensitivity requires choosing standard mode again or a new calibration.
6. Offer “That was not a shake” right after the light turns on unexpectedly. Add only the explicitly marked vector to a candidate profile. Keep the previous profile for undo. The light turning off automatically is not evidence of a mistake. Show “Delete my profile” separately from the statistics.

## Evaluation

First run in shadow mode, where the basic rule is in control and the model is only compared. Take a short guided test with 5 new intentional gestures and 5 everyday movements. If the model misses more than 1 of 5 or wrongly accepts more than the basic rule, recommend standard mode. Show the actual counts and let the user activate the profile. Five trials are a start, not a reliable quality measure.

For development, compare on the same separate recording sessions with 30 intentional gestures and at least 30 min of everyday activity. Log hits, misses, false starts per hour and the median delay from the second peak. Repeat with the other hand. Keep evaluation sessions out of the training. Consider a small local neural network only with more labelled data and a measurable improvement over this baseline.
