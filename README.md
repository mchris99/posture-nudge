# Posture Nudge

Posture reminders on a schedule, delivered to a Fitbit Charge 5 (or any band that mirrors phone
notifications), plus an offline catalog of posture exercises.

- **Clean notification panel.** Every nudge reuses one notification slot and removes itself after
  a timeout you choose (60 s by default). The phone makes no sound; the band does the buzzing.
- **Everything stays on the phone.** No internet permission, no account, no analytics, no history.
  The app stores only your schedules and settings.
- **No battery exemption.** Reminders use Doze-friendly inexact alarms. An optional *Exact timing*
  switch uses Android's separate "Alarms & reminders" permission.

## How it reaches the Charge 5

The Charge 5 can't run third-party apps. Posture Nudge posts a short phone notification, and the
Fitbit app relays it to the band, which vibrates. Then the phone notification clears itself.

One-time setup in the Fitbit app: **profile > Charge 5 > Notifications > App notifications >
Posture Nudge: on**.

## Build and run

1. Install [Android Studio](https://developer.android.com/studio) (any 2025 or newer release).
2. **File > Open** and pick this folder. Let Gradle sync; accept any suggested upgrades.
3. Turn on USB debugging on your phone, plug it in, and press **Run**.

Unit tests: `./gradlew test` (or right-click `app/src/test` > Run tests). They cover the
scheduler, including daylight saving changes, pauses, snoozes and late alarms.

## Project layout

```
app/src/main/java/io/github/mchris99/posturenudge/
  domain/   Pure Kotlin, no Android: schedules, NudgePlanner (next-nudge logic), cues, catalog parser
  data/     DataStore storage (schedules + settings only) and the bundled exercise catalog
  alarm/    NudgeScheduler (the single alarm), receivers for fire / Done / Snooze / reboot, debug log
  notify/   Notification channels and the self-clearing nudge
  ui/       Compose screens: Schedule, Exercises, Settings (incl. "Test my Fitbit")
app/src/main/assets/exercises.json   Exercise catalog: edit this to add or change exercises
docs/       Phase 0 test checklist, privacy policy, Play release steps
```

## Scheduling design

The app keeps exactly one alarm set: the next nudge. Each time it fires, changes, or the phone
reboots, the next time is recomputed from scratch on a fixed grid (start, start + interval, ...).
An alarm that arrives more than half an interval late is skipped instead of shown, so you never
get a burst of stale nudges. Minimum interval is 15 minutes, which stays under Android's limit
of 7 while-idle alarms per hour in Doze.

Each schedule can also have a **random offset** of up to a third of its interval. Every nudge
moves up to that many minutes early or late, but the grid underneath stays put, so offsets never
add up over the day. Each slot's offset is seeded by the schedule and the slot, so planning again
after a reboot or an edit gives the same time. An offset that would leave the schedule's hours or
land in quiet time is dropped for that slot.

Tapping **Done** on a nudge counts as using the app, which keeps Android from moving it into a
lower App Standby Bucket where alarms are rationed.

## License

MIT. See [LICENSE](LICENSE).

## Test builds on your phone

Every push to `main` runs the unit tests and builds a debug APK (see `.github/workflows/build.yml`).
To install the newest one:

1. On the phone, open this repo on github.com (signed in), go to **Releases > Test build**.
2. Download `PostureNudge-debug.apk` and open it.
3. The first time, Android asks to allow installs from your browser: allow it for that app only.

Builds share one debug signing key (`app/debug.keystore`), so each new test build installs over the
last one and keeps your schedules. Play Store releases use a separate upload key that is never
committed.

## Exercise animations

The looping animations in `app/src/main/assets/anim/` are original stick-figure drawings made by
`tools/make_exercise_gifs.py` (needs Pillow). To change one, edit its keyframes in that script and
run `python3 tools/make_exercise_gifs.py <exercise_id>`. A unit test checks that every exercise in
`exercises.json` has an animation.
