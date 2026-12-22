# SongAI Arena Mobile

Android-first rebuild of SongAI Arena. The legacy `songaitr/Songaitv` repository is a read-only reference and is never modified by this project.

## Current implementation status

This repository is being rebuilt in stages:
- Native Android application shell and offline-first competition flow.
- Question bank and local settings persistence.
- Optional TikTok LIVE comment adapter, isolated from the competition engine.
- Embedded Node.js runtime evaluation for the existing `tiktok-live-connector` bridge.

**TikTok connection is optional.** The arena, question bank, timer and stage must remain usable when TikTok is disconnected or unavailable.

## Build

GitHub Actions builds a debug APK on pushes and pull requests. A release build requires signing secrets; never commit a keystore.

## Important engineering constraints

- Keep the legacy repository untouched.
- Never commit `songai-release.jks`, cookies, TikTok credentials or signing material.
- Username-only public LIVE access is not guaranteed by TikTok; verify against a real LIVE session.
- The current maintained public `nodejs-mobile` release line is Node 18.20.4, while the existing bridge dependency requires Node 20+. Newer Node 24 mobile builds found during research are prerelease builds and must pass device/ABI/lifecycle tests before production use.
- `tiktok-live-connector` is AGPL-3.0; resolve distribution/compliance obligations before commercial release.

## Architecture

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) and [docs/VALIDATION.md](docs/VALIDATION.md).
