# Architecture and migration plan

## Reference-only legacy review

The old `Songaitv` project remains read-only. Its feature inventory includes a Compose-based home/admin/question-bank/settings/stage experience, SQLite-backed question management, CSV import, answer reveal, winner announcement, timer and bundled sound/stage resources. Its TikTok bridge expected a separately running Node process; the new app must not require that external process.

## New design

- **Arena domain:** independent of network connectivity; timers, question selection, reveal and winner display remain usable offline.
- **Question bank:** local question data and CRUD stay in the Android app.
- **Answer judge:** Turkish-aware exact matching, punctuation/spacing normalization and first-winner-only semantics.
- **LIVE transport:** the embedded Node.js runtime runs inside the APK. The Node entry point connects to a public TikTok LIVE using the username and listens for chat events.
- **Local bridge:** Node emits authenticated Server-Sent Events over loopback HTTP. A random per-process bearer token prevents unrelated local clients from using the bridge. Kotlin converts events to `LiveCommentEvent`.
- **Stage:** `LiveCommentCoordinator` accepts events only while a question is active and forwards the first correct user to the existing answer/winner presentation.
- **Settings:** connection lifecycle and status remain optional; failures never block offline competition.

## Embedded runtime

The build pins Node.js mobile `v24.22.1-0` lite archive and verifies its SHA-256 before extracting the Android shared libraries and headers. The release is prerelease, so this is an experimental in-app runtime until native build, ABI, memory, lifecycle and physical-device tests pass. The app sets Android-specific `HOME` and `TMPDIR` paths before Node starts.

The connector package is pinned to `tiktok-live-connector@2.3.0-beta1`. It uses TikTok's unofficial Webcast interface; TikTok can change that protocol without notice. No session cookies or login credentials are requested or stored.

## Compatibility

The legacy application ID was `com.songai.arena`. Debug builds use a `.dev` suffix so they do not overwrite the user's existing installation. Release builds keep the original application ID. Updating an installed release requires the original signing key; never upload it to GitHub.
