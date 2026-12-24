# SongAI Arena Cloud Bridge

Node.js bridge for SongAI Arena. It keeps TikTok LIVE support and adds official Kick OAuth + signed webhook chat support.

## Runtime
- Node.js 20+
- Build: npm install
- Start: npm start
- Health: GET /health
- WebSocket: wss://<service-host>
- Kick webhook: POST /webhooks/kick
- Kick OAuth callback: https://<service-host>/kick/callback

## Render environment variables
- KICK_CLIENT_ID: Kick Developer app Client ID
- KICK_CLIENT_SECRET: Kick Developer app Client Secret
- KICK_REDIRECT_URI: exact callback URL registered in Kick, e.g. https://songai-tiktok-bridge.onrender.com/kick/callback

Never place Kick client secrets in the Android APK or source repository.

## Kick Developer app setup
1. Enable 2FA on the Kick account.
2. Create an app in Kick Account Settings > Developer.
3. Register redirect URL: https://songai-tiktok-bridge.onrender.com/kick/callback
4. Enable webhooks and set URL: https://songai-tiktok-bridge.onrender.com/webhooks/kick
5. Add the Client ID and Client Secret to Render environment variables.
6. Grant scopes user:read and events:subscribe during OAuth.

## WebSocket messages
Client -> server:
- TikTok: {"type":"connect","username":"public_tiktok_username"}
- Both platforms: {"type":"set_answer","questionId":"question-1","answer":"answer"}
- Kick OAuth: {"type":"kick_auth_start"}
- Kick disconnect: {"type":"kick_disconnect"}
- TikTok disconnect: {"type":"disconnect"}

Server -> client:
- status, tiktok_status, chat, question, winner, error
- Kick: kick_auth_url, kick_status

Kick webhooks are verified against Kick's current public key before messages are processed. Only the authorized broadcaster's chat is forwarded to its active app session.
