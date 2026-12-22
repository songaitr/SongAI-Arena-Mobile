# Validation checklist

## Automated CI

- [ ] Debug APK builds on GitHub Actions with the pinned Node mobile runtime.
- [ ] Kotlin unit tests pass for Turkish exact-answer matching and first-winner-only behavior.
- [ ] Native C++ JNI bridge compiles for arm64-v8a, armeabi-v7a and x86_64.
- [ ] Debug APK artifact is uploaded.

## Android app behavior

- [ ] Home, settings, question bank and stage open without TikTok.
- [ ] Timer starts, stops and resets reliably.
- [ ] Answer reveal and winner presentation work manually and through LIVE events.
- [ ] Settings and question bank survive app restart.
- [ ] Connection failure does not block the offline competition.
- [ ] Embedded Node runtime starts with app-private HOME/TMPDIR paths.
- [ ] Local event bridge rejects requests without its per-process bearer token.

## Real-device LIVE acceptance (not yet certified)

- [ ] Install on a physical arm64 Android device.
- [ ] Connect to a public TikTok LIVE by broadcaster username without login cookies.
- [ ] Receive live comments in the app.
- [ ] First exact correct answer reveals the answer and displays the correct username.
- [ ] Later correct comments do not replace the winner.
- [ ] Next question resets winner selection.
- [ ] Disconnect, reconnect, screen-off, foreground/background and network-loss cases behave safely.
- [ ] Measure APK size, memory and battery use during a sustained LIVE.

- [ ] Review the pinned connector and all transitive dependency licenses before commercial distribution.
- [ ] Release signing verified with the user's existing key if in-place upgrade is required.
