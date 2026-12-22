# ADR-001: Android-compatible TikTok LIVE ingestion

## Decision status

An in-app experimental integration has been implemented. It is not certified production-ready until CI passes with the native runtime and a physical-device public LIVE test succeeds.

## Findings

- TikTok does not document a general-purpose official public API for reading arbitrary LIVE chat events.
- `tiktok-live-connector` receives public comments through TikTok's internal Webcast service. It is unofficial/reverse-engineered and can break when TikTok changes its protocol.
- The pinned connector package is `2.3.0-beta1`, declares Node.js >=20 and MIT in its package metadata. The exact dependency tree still requires license review before commercial distribution.
- The `fogtape/nodejs-mobile` project publishes a Node.js 24.22.1-0 Android lite archive for arm64-v8a, armeabi-v7a and x86_64. The release is prerelease. The build pins its SHA-256 and verifies it before extracting the native library.

## Implemented architecture

1. Keep the arena and answer judge independent of TikTok connectivity.
2. Normalize public LIVE chat events into `LiveCommentEvent` in Kotlin.
3. Use `LiveCommentCoordinator` to accept comments only during an active question and emit exactly one first winner.
4. Run Node.js inside the Android app process via JNI and `libnode.so`; no Termux or user-operated external server.
5. Node listens on TikTok LIVE and publishes chat/status events over a loopback SSE endpoint protected by a random per-process bearer token.
6. Kotlin forwards comment events to the coordinator, which triggers the existing stage answer reveal and winner display.

## Build and validation gates

- GitHub Actions downloads the pinned mobile runtime archive, verifies SHA-256, installs the pinned connector and builds the native Android bridge.
- Unit tests cover exact answer matching, Turkish normalization, first-winner-only behavior and per-question reset.
- A successful APK build is not proof of TikTok connectivity. Production readiness requires a real public LIVE test on a physical device, including comments, winner display, reconnect, lifecycle, memory and battery checks.
- If TikTok or the third-party signing provider changes behavior, report a connection error and keep offline competition usable.

## Security and operational constraints

- No TikTok password, session cookie or account login is requested.
- The local bridge binds only to 127.0.0.1 and requires a random bearer token.
- Never commit secrets, signing keys or keystores.
- The connector is unofficial and service availability is not guaranteed. Commercial distribution requires review of all transitive dependency licenses.
