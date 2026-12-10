# Publishing to Google Play

Rules checked December 2026. Recheck the Play Console help pages before starting, since they change.

## Before the closed test

- [ ] Finish Phase 0 and set the defaults it found.
- [ ] Replace the placeholder launcher icon if you want a custom one (Play needs a 512x512 PNG too).
- [ ] Publish `docs/privacy-policy.md` as a web page (for example on your github.io site) and keep the URL.
- [ ] Create an upload key in Android Studio: **Build > Generate Signed App Bundle**. Back up the
      keystore and its passwords somewhere safe; never commit them (they're in `.gitignore`).
- [ ] Build a release bundle (`.aab`).

## Play Console

- [ ] Register a personal developer account (one-time US$25 fee, identity verification).
- [ ] Create the app: free, no ads, no in-app purchases.
- [ ] **Data safety:** no data collected, no data shared.
- [ ] **Privacy policy:** the URL from above.
- [ ] **App category:** Health & Fitness. Describe it as a reminder and stretching aid, not a
      medical device. Mention the in-app disclaimer.
- [ ] **Exact alarm declaration** (if Play asks about `SCHEDULE_EXACT_ALARM`): it's an optional,
      user-enabled setting for on-time reminders; the app works without it.
- [ ] Store listing: short description, full description, at least 2 phone screenshots.

## Closed test (required for new personal accounts)

New personal accounts must run a closed test with **at least 12 testers opted in for 14 days in a
row** before applying for production access.

- [ ] Line up 15 or more testers first, so a few dropouts don't reset the clock.
- [ ] Create the closed testing track, add testers' Google account emails, upload the `.aab`.
- [ ] Send testers the opt-in link. They must opt in and install from Play (sideloading doesn't count).
- [ ] Check the opted-in count every few days.
- [ ] After 14 days, apply for production and answer the questions about the test.

## After launch

- [ ] Push the code to GitHub (mchris99) so people can check the privacy claims.
- [ ] Bump `versionCode` and `versionName` in `app/build.gradle.kts` for every update.
