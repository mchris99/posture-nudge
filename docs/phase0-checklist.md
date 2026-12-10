# Phase 0: test with your phone and Charge 5

Do this with a **debug** build (the Run button in Android Studio). It answers the questions the
plan couldn't settle from documentation. About one weekend, mostly waiting.

## Setup

- [ ] Install the app, allow notifications.
- [ ] Fitbit app: profile > Charge 5 > Notifications > App notifications > Posture Nudge on.
- [ ] Phone ringer on (not Silent or Vibrate) for the first round of tests.
- [ ] Charge 5: Do Not Disturb and Sleep mode off.

## 1. Which notification mode buzzes the band?

Settings > Test my Fitbit. Send each test and write down what happens.

| Mode | Clears after | Band buzzed? | Text shown on band? |
| --- | --- | --- | --- |
| Wrist | 60 s | | |
| Wrist | 15 s | | |
| Wrist (quieter) | 60 s | | |
| Wrist (quieter) | 15 s | | |
| Silent | 60 s | | |

Then set **Nudge mode** to the quietest mode that buzzed, and **Nudge clears after** to the
shortest timeout that still buzzed.

## 2. Silent phone

- [ ] Put the phone on Vibrate, send a Wrist test. Buzzed?
- [ ] Put the phone on Silent, send a Wrist test. Buzzed?
- [ ] If not: in the Fitbit app's notification settings, look for the vibration / silent mode
      option, turn it on, and retest.

## 3. Real schedule, phone idle

- [ ] Make a test schedule: today, every 15 minutes, for 3 hours.
- [ ] Leave the phone face-down on a desk, screen off, unplugged.
- [ ] Settings > Debug log afterward: compare `planned` and `fired ... late=` times.
      Note the largest delay: ________
- [ ] Repeat with **Exact timing** on. Largest delay: ________

## 4. Does tapping Done keep the app active?

Run this over 2 or 3 days:

- [ ] Day A: don't open the app or tap anything on nudges. Check the log in the evening:
      did nudges thin out to about 2 per hour?
- [ ] Day B: tap **Done** on a few nudges. Did the full schedule keep firing?

Optional, with USB debugging: `adb shell am get-standby-bucket io.github.mchris99.posturenudge`
before and after tapping Done (10 = Active, 20 = Working set, 30 = Frequent, 40 = Rare).

## 5. Reboot and updates

- [ ] Reboot the phone and don't open the app. Does the next nudge still arrive?
- [ ] Change the phone's time zone, then back. Is the "Next nudge" time still right?

## Results

Record the defaults you chose here, then update `Settings()` in `domain/Schedule.kt` so new
installs start with them.

- Default mode: ________
- Default timeout: ________
- Typical drift with phone idle: ________
