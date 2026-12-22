# SongAI Arena Mobile

Android-first rebuild of SongAI Arena. The legacy `songaitr/Songaitv` repository is a read-only reference and is never modified by this project.

## Current implementation

- Android home, stage, question bank, settings, timer and answer reveal.
- Offline-first competition flow; TikTok connectivity is optional.
- Turkish-aware exact-answer judging. The first valid correct comment wins once per question.
- Embedded Node.js 24 mobile runtime and an in-app TikTok LIVE connector bridge. The APK does not require Termux or a separately operated server.
- The stage consumes LIVE comments and automatically reveals the correct answer and winner when the first exact match arrives.

## TikTok LIVE connection

1. Open **Ayarlar** and enter the broadcaster's public TikTok username (without the @ is also accepted).
2. Save settings and select **TIKTOK LIVE'A BAĞLAN**.
3. Open a question on the stage and press **BAŞLAT**. The first exact correct comment wins.
4. The stage reveals the answer and displays the winning TikTok username. Start the next round to reset the judge.

The connector reads public LIVE events through TikTok's internal Webcast interface. It is unofficial/reverse-engineered, so TikTok protocol changes, account/region restrictions, network conditions or the sign provider can interrupt service. It does not need the broadcaster's TikTok password or session cookie.

## Build

GitHub Actions downloads and verifies the pinned Node.js mobile lite archive, installs the pinned connector package, runs Kotlin unit tests, compiles the native Android bridge and uploads a debug APK. The embedded runtime is currently a prerelease build; real-device testing is still required before a production release.

## Important engineering constraints

- Keep the legacy repository untouched.
- Never commit TikTok cookies, passwords, API secrets or signing material.
- Do not claim the LIVE integration is production-ready until a real public LIVE test confirms connect, comment receipt, first-winner display, disconnect and reconnect.
- Review the exact package and transitive dependency licenses before commercial distribution. The pinned connector package metadata declares MIT; the Node.js mobile runtime is MIT.

## Architecture

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md), [docs/ADR-001-TIKTOK-ANDROID-INGESTION.md](docs/ADR-001-TIKTOK-ANDROID-INGESTION.md) and [docs/VALIDATION.md](docs/VALIDATION.md).
