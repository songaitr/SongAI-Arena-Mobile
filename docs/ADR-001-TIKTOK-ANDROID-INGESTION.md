# ADR-001: Android-compatible TikTok LIVE ingestion

## Decision status

Implementation direction selected for a contained Android experiment. Production readiness remains gated on reproducible packaging, CI and a real-device LIVE test.

## Findings

- The desktop-oriented TikTokLiveJava client is not a safe direct Android dependency. Its documented dependency graph includes JVM-oriented networking; a direct Android integration risks runtime incompatibility.
- TikTok's public Android SDK does not document a general-purpose real-time LIVE chat event stream.
- The current `tiktok-live-connector` family reads public LIVE events through TikTok's internal Webcast service. It is unofficial/reverse-engineered, can break when TikTok changes its protocol, and its maintainers explicitly warn against treating it as a production API.
- A newer Node.js 24 mobile build is now available from the `fogtape/nodejs-mobile` project. The pinned `v24.22.1-0` Android release provides full and lite archives, with Android ABI libraries. It is explicitly marked prerelease, so it is an experimental embedded-runtime candidate rather than a stable dependency.
- The `lite` flavor is described as retaining networking, compression, module loading and Unicode functionality, which makes it a candidate for the connector. Its binary is still substantial and must be measured in the resulting APK.

## Implementation direction

1. Keep the arena and answer-judging engine independent of TikTok connectivity.
2. Implement and unit-test Turkish-aware exact-answer matching in Kotlin.
3. Integrate a pinned Node.js 24.22.1-0 mobile runtime inside the APK (no Termux, external server or separately installed runtime). Pin the exact archive URL and SHA-256, extract only required Android ABIs, and verify exported symbols/headers before linking.
4. Bundle a pinned, license-reviewed TikTok connector build with a small Node entry point that emits structured comment events to Kotlin. Do not request or store session cookies for public comment reading.
5. If native runtime packaging, app lifecycle, network reconnection, memory usage or real-device tests fail, do not label the LIVE reader as working and do not ship it as production-ready.
6. Validate with a real public TikTok LIVE: connect, receive comments, identify the first exact correct answer, publish the winner to the stage, disconnect cleanly, and reconnect after lifecycle changes.

## Legal and operational constraints

- Review the exact connector package and all transitive dependency licenses before distribution. The commonly used upstream connector has had AGPL-licensed releases; do not assume a fork or newer version changes the obligations without checking its package metadata and source license.
- Never store TikTok session cookies, API secrets or signing keys in source control.
- Provide a clear in-app notice that LIVE comment ingestion relies on an unofficial integration and may be interrupted by TikTok changes.
