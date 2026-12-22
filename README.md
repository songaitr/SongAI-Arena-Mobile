# SongAI Arena — preserved legacy Android app + Termux TikTok bridge

This branch restores the original Songaitv Android application source without redesigning its screens or changing its existing question-bank, stage, audio, timer, settings, or manual controls.

## Android app
- Original Kotlin/Jetpack Compose source, application ID `com.songai.arena`.
- Original arena background and four original WAV audio assets are fetched from the read-only source repository during CI.
- Build: GitHub Actions → **SongAI Arena — Legacy + Termux Bridge** → latest run → artifact **SongAI-Arena-Legacy-Debug**.

## TikTok LIVE through Termux
The Android app connects to `ws://127.0.0.1:8765` and posts the active answer to `http://127.0.0.1:8765/answer`. Start the bridge on the same Android phone in Termux:

```bash
pkg update -y
pkg install nodejs-lts git -y
git clone --branch feature/legacy-songaitv-termux-bridge https://github.com/songaitr/SongAI-Arena-Mobile.git
cd SongAI-Arena-Mobile/termux-bridge
npm install
npm start -- @TIKTOK_KULLANICI_ADI
```

Replace `@TIKTOK_KULLANICI_ADI` with the public TikTok LIVE broadcaster username. Keep Termux running while the competition is active, then open SongAI Arena. The bridge binds only to localhost (127.0.0.1); it does not expose a network port.

The bridge sends chat messages to the app and emits exactly one winner for the first exact normalized answer per question. The next question resets winner detection. No TikTok password, session cookie, or account login is requested.

## Important
TikTok LIVE comment access uses the unofficial community-maintained `tiktok-live-connector` package and can stop working if TikTok changes its protocol. A successful APK build does not prove a live TikTok session works; test with an actual public LIVE session on the target phone.
