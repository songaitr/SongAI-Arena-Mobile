# ADR-001: Android-compatible TikTok LIVE ingestion

## Decision status

Research decision; implementation remains gated on a reproducible Android runtime and a real-device LIVE test.

## Findings

- The desktop-oriented TikTokLiveJava client is not a safe direct Android dependency. Its documented dependency graph includes JVM-oriented networking; an upstream project discussion explicitly notes Android incompatibility around `java.net.http.HttpClient` and recommends a WebSocket server boundary.
- TikTok's public Android SDK documents authentication, sharing and related app integrations; it does not document a general-purpose real-time LIVE chat event stream.
- The existing legacy bridge is based on `tiktok-live-connector`, so it needs a Node runtime compatible with that package.
- The stable nodejs-mobile release line is Node 18.20.4, while current mobile Node 24 builds found during research are prerelease/community builds. They are a possible embedded-runtime path, but must not be treated as production-ready without pinned binaries, checksums, ABI coverage and physical-device lifecycle testing.

## Implementation direction

1. Keep the arena and answer-judging engine independent of TikTok connectivity.
2. Implement and unit-test Turkish-aware exact-answer matching in Kotlin.
3. Evaluate an embedded Node 24 runtime only as a contained experiment; no external Termux process is acceptable for the intended user experience.
4. If the embedded runtime cannot pass reproducible device tests, stop rather than ship a fragile APK or claim the LIVE reader works.
5. Validate against a real public TikTok LIVE. The Webcast integration is unofficial and may break when TikTok changes its protocol.

## Legal and operational constraints

Review the `tiktok-live-connector` AGPL-3.0 obligations before distributing a commercial APK. Never store TikTok session cookies, API secrets or signing keys in source control.
