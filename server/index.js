import { createServer } from 'node:http';
import { WebSocketServer, WebSocket } from 'ws';
import { TikTokLiveConnection, WebcastEvent, ControlEvent } from 'tiktok-live-connector';

const PORT = Number(process.env.PORT || 10000);
const MAX_CLIENTS = Number(process.env.MAX_CLIENTS || 20);
const sessions = new Map();

function normalize(value = '') {
  return String(value)
    .toLocaleLowerCase('tr-TR')
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .replace(/ı/g, 'i')
    .replace(/[’'`]/g, '')
    .replace(/[^\p{L}\p{N}]+/gu, ' ')
    .trim()
    .replace(/\s+/g, ' ');
}

function send(socket, payload) {
  if (socket.readyState === WebSocket.OPEN) socket.send(JSON.stringify(payload));
}

const server = createServer((req, res) => {
  res.setHeader('Content-Type', 'application/json; charset=utf-8');
  if (req.method === 'GET' && req.url === '/health') {
    res.writeHead(200);
    return res.end(JSON.stringify({ ok: true, service: 'songai-tiktok-bridge', activeSessions: sessions.size }));
  }
  res.writeHead(404);
  res.end(JSON.stringify({ ok: false, error: 'Not found' }));
});

const wss = new WebSocketServer({ server, maxPayload: 16 * 1024 });
wss.on('connection', socket => {
  if (sessions.size >= MAX_CLIENTS) {
    send(socket, { type: 'error', message: 'Sunucu şu anda dolu. Daha sonra tekrar deneyin.' });
    socket.close(1013, 'Server busy');
    return;
  }

  const state = { connection: null, username: '', expectedAnswer: '', questionId: '', winner: null };
  sessions.set(socket, state);
  send(socket, { type: 'status', connected: true, bridge: true });

  socket.on('message', async raw => {
    let data;
    try { data = JSON.parse(raw.toString()); }
    catch { return send(socket, { type: 'error', message: 'Geçersiz mesaj biçimi.' }); }

    if (data.type === 'connect') {
      const username = String(data.username || '').trim().replace(/^@/, '');
      if (!/^[a-zA-Z0-9._]{2,24}$/.test(username)) {
        return send(socket, { type: 'tiktok_status', connected: false, error: 'Geçerli bir TikTok kullanıcı adı girin.' });
      }
      if (state.connection) {
        try { await state.connection.disconnect(); } catch {}
        state.connection = null;
      }
      state.username = username;
      state.expectedAnswer = '';
      state.questionId = '';
      state.winner = null;
      send(socket, { type: 'tiktok_status', connected: false, connecting: true, username });

      const connection = new TikTokLiveConnection(username);
      state.connection = connection;

      connection.on(ControlEvent.CONNECTED, room => {
        if (state.connection !== connection) return;
        send(socket, { type: 'tiktok_status', connected: true, username, roomId: String(room.roomId || '') });
      });
      connection.on(ControlEvent.ERROR, error => {
        if (state.connection !== connection) return;
        send(socket, { type: 'tiktok_status', connected: false, username, error: String(error?.info || error?.message || 'TikTok bağlantı hatası') });
      });
      connection.on(ControlEvent.DISCONNECTED, () => {
        if (state.connection === connection) send(socket, { type: 'tiktok_status', connected: false, username });
      });
      connection.on(WebcastEvent.CHAT, event => {
        if (state.connection !== connection) return;
        const username = event.user?.displayId || event.user?.uniqueId || 'Bilinmeyen';
        const displayName = event.user?.nickname || username;
        const userId = String(event.user?.id || username);
        const content = String(event.content || '').trim();
        send(socket, { type: 'chat', username, displayName, userId, content });
        if (!state.expectedAnswer || state.winner || !content) return;
        if (normalize(content) === normalize(state.expectedAnswer)) {
          state.winner = { username, displayName, userId, answer: content, questionId: state.questionId, receivedAt: new Date().toISOString() };
          send(socket, { type: 'winner', ...state.winner });
        }
      });
      try {
        await connection.connect();
      } catch (error) {
        if (state.connection === connection) {
          send(socket, { type: 'tiktok_status', connected: false, username, error: String(error?.message || error) });
        }
      }
      return;
    }

    if (data.type === 'set_answer') {
      state.expectedAnswer = String(data.answer || '').trim();
      state.questionId = String(data.questionId || Date.now());
      state.winner = null;
      send(socket, { type: 'question', questionId: state.questionId, answerReady: Boolean(state.expectedAnswer) });
      return;
    }

    if (data.type === 'disconnect') {
      if (state.connection) {
        try { await state.connection.disconnect(); } catch {}
        state.connection = null;
      }
      state.username = '';
      send(socket, { type: 'tiktok_status', connected: false });
    }
  });

  socket.on('close', async () => {
    sessions.delete(socket);
    if (state.connection) {
      try { await state.connection.disconnect(); } catch {}
      state.connection = null;
    }
  });

  socket.on('error', error => console.error('WebSocket error:', error.message));
});

server.listen(PORT, '0.0.0.0', () => console.log(`SongAI TikTok bridge listening on port ${PORT}`));
process.on('SIGTERM', () => {
  for (const [socket, state] of sessions) {
    try { state.connection?.disconnect(); } catch {}
    socket.close();
  }
  server.close(() => process.exit(0));
});
