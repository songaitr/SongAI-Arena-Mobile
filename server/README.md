# SongAI TikTok Cloud Bridge

Node.js WebSocket bridge for SongAI Arena. Each WebSocket connection owns an independent TikTok LIVE session.

## Runtime
- Node.js 20+
- Build: npm install
- Start: npm start
- Health: GET /health
- WebSocket: wss://<service-host>

## WebSocket messages
Client -> server:
- {"type":"connect","username":"public_tiktok_username"}
- {"type":"set_answer","questionId":"question-1","answer":"answer"}
- {"type":"disconnect"}

Server -> client:
- status, tiktok_status, chat, question, winner, error

Only public TikTok LIVE usernames are used. Do not send TikTok passwords, cookies, or session tokens.
