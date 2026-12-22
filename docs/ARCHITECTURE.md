# Architecture and migration plan

## Reference-only legacy review

The old `Songaitv` project remains read-only. Its feature inventory includes a Compose-based home/admin/question-bank/settings/stage experience, SQLite-backed question management, CSV import, answer reveal, winner announcement, timer and bundled sound/stage resources. Its TikTok bridge is a localhost WebSocket/HTTP client that expects an external Node process on port 8765.

## New design

- **Arena domain:** independent of any network adapter; timers, question selection, reveal and winner display work offline.
- **Question repository:** local persistence and import/export are separate from UI.
- **TikTok adapter:** optional connection lifecycle, configurable public LIVE username, connection status and normalized answer matching.
- **Settings:** always accessible; connection failures never block the stage.
- **Runtime boundary:** Android app owns lifecycle and UI. Any embedded Node process must be started/stopped safely and isolated from the arena engine.

## Embedded runtime decision

The existing bridge uses `tiktok-live-connector`, which requires a newer Node runtime than the stable upstream `nodejs-mobile` 18.20.4 package. A Node 24 mobile fork exists but is prerelease. We will not label an APK production-ready until the chosen runtime has reproducible pinned binaries, checksums, ABI coverage, foreground/background lifecycle tests and a real TikTok LIVE test.

## Compatibility

The legacy application ID was `com.songai.arena`. Debug builds use `.dev` suffix so they do not overwrite the user's existing installation. Release builds keep the original application ID. Updating an installed release requires the original signing key; never upload it to GitHub.
