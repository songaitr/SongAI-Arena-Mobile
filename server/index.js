import { createServer } from 'node:http';
import { WebSocketServer, WebSocket } from 'ws';
import { TikTokLiveConnection, WebcastEvent, ControlEvent } from 'tiktok-live-connector';
import { randomBytes, createHash, createPublicKey, verify as verifySignature } from 'node:crypto';

const PORT = Number(process.env.PORT || 10000);
const MAX_CLIENTS = Number(process.env.MAX_CLIENTS || 20);
const sessions = new Map();
const kickSessions = new Map();
const kickOAuthStates = new Map();
const seenKickEvents = new Map();
const KICK_REDIRECT_URI = process.env.KICK_REDIRECT_URI || 'https://songai-tiktok-bridge.onrender.com/kick/callback';
const KICK_WEBHOOK_PATH = '/webhooks/kick';

function normalize(value = '') {
  return String(value).toLocaleLowerCase('tr-TR').normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '').replace(/ı/g, 'i')
    .replace(/[’'`]/g, '').replace(/[^\p{L}\p{N}]+/gu, ' ').trim().replace(/\s+/g, ' ');
}
function send(socket, payload) {
  if (socket.readyState === WebSocket.OPEN) socket.send(JSON.stringify(payload));
}
function html(message) {
  return '<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width"><title>SongAİ Arena</title><body style="font:16px sans-serif;background:#071329;color:white;padding:32px;text-align:center"><h2>SongAİ Arena</h2><p>' + message + '</p><p>Bu sayfayı kapatıp uygulamaya dönebilirsin.</p></body>';
}
let cachedKickPublicKey = null;
let cachedKickPublicKeyAt = 0;
async function getKickPublicKey() {
  if (cachedKickPublicKey && Date.now() - cachedKickPublicKeyAt < 5 * 60 * 1000) return cachedKickPublicKey;
  const response = await fetch('https://api.kick.com/public/v1/public-key', {
    headers: { Accept: 'application/json' }
  });
  const responseText = await response.text();
  if (!response.ok) throw new Error('Kick public key alınamadı (HTTP ' + response.status + ')');
  let publicKey = responseText.trim();
  try {
    const parsed = JSON.parse(responseText);
    publicKey = parsed?.data?.public_key ?? parsed?.public_key ??
      parsed?.data?.publicKey ?? parsed?.data ?? parsed?.publicKey ?? publicKey;
  } catch {}
  if (publicKey && typeof publicKey === 'object' && publicKey.data) {
    publicKey = publicKey.data.public_key || publicKey.data.publicKey || publicKey.data;
  }
  if (typeof publicKey === 'string') {
    publicKey = publicKey.trim().replace(/\\r?\\n/g, '\n');
  }
  if (!publicKey || (typeof publicKey !== 'string' && typeof publicKey !== 'object')) {
    throw new Error('Kick public key yanıtında kullanılabilir anahtar bulunamadı');
  }
  cachedKickPublicKey = publicKey;
  cachedKickPublicKeyAt = Date.now();
  return publicKey;
}
async function verifyKickWebhook(headers, rawBody) {
  const id = headers['kick-event-message-id'];
  const timestamp = headers['kick-event-message-timestamp'];
  const signature = headers['kick-event-signature'];
  if (!id || !timestamp || !signature) return false;
  const keyValue = await getKickPublicKey();
  let key;
  if (keyValue && typeof keyValue === 'object' && keyValue.kty === 'RSA') {
    key = createPublicKey({ key: keyValue, format: 'jwk' });
  } else {
    const normalized = String(keyValue).trim().replace(/\\r?\\n/g, '\n');
    if (normalized.includes('-----BEGIN')) {
      key = createPublicKey({ key: normalized, format: 'pem' });
    } else {
      const decoded = Buffer.from(normalized, 'base64');
      const decodedText = decoded.toString('utf8').trim();
      key = decodedText.startsWith('-----BEGIN')
        ? createPublicKey({ key: decodedText, format: 'pem' })
        : createPublicKey({ key: decoded, format: 'der', type: 'spki' });
    }
  }
  const signedPayload = Buffer.from(id + '.' + timestamp + '.' + rawBody, 'utf8');
  return verifySignature('RSA-SHA256', signedPayload, key, Buffer.from(signature, 'base64'));
}
async function getKickUser(accessToken) {
  const response = await fetch('https://api.kick.com/public/v1/users', {
    headers: { Authorization: 'Bearer ' + accessToken }
  });
  const json = await response.json();
  if (!response.ok || !json.data?.[0]) throw new Error('Kick kullanıcı bilgisi alınamadı');
  return json.data[0];
}
async function getKickStreamConfig(accessToken) {
  const response = await fetch('https://api.kick.com/public/v1/channels', {
    headers: { Authorization: 'Bearer ' + accessToken, Accept: 'application/json' }
  });
  const json = await response.json().catch(() => ({}));
  if (!response.ok) throw new Error(json.message || json.error_description || 'Kick yayın bilgileri alınamadı');
  const channel = json.data?.[0];
  const stream = channel?.stream || {};
  const url = stream.url || stream.stream_url || '';
  const key = stream.key || stream.stream_key || '';
  if (!url || !key) throw new Error('Kick yayın adresi/anahtarı alınamadı. streamkey:read iznini verip hesabı yeniden bağlayın.');
  return { url: String(url), key: String(key) };
}
async function subscribeKickChat(accessToken, broadcasterUserId) {
  const response = await fetch('https://api.kick.com/public/v1/events/subscriptions', {
    method: 'POST',
    headers: { Authorization: 'Bearer ' + accessToken, 'Content-Type': 'application/json' },
    body: JSON.stringify({
      broadcaster_user_id: Number(broadcasterUserId),
      events: [{ name: 'chat.message.sent', version: 1 }],
      method: 'webhook'
    })
  });
  const json = await response.json().catch(() => ({}));
  console.log('Kick chat subscription:', JSON.stringify({ status: response.status, ok: response.ok, result: json }));
  if (!response.ok) throw new Error(json.message || json.error || 'Kick sohbet aboneliği oluşturulamadı');
  return json;
}
function finishKickAnswer(socket, state, message) {
  const username = String(message.sender?.username || message.sender?.slug || 'Bilinmeyen');
  const displayName = String(message.sender?.username || username);
  const content = String(message.content || '').trim();
  send(socket, { type: 'chat', platform: 'kick', username, displayName, userId: String(message.sender?.user_id || username), content });
  if (!state.expectedAnswer || state.winner || !content) return;
  if (normalize(content) === normalize(state.expectedAnswer)) {
    state.winner = { username, displayName, userId: String(message.sender?.user_id || username), answer: content, questionId: state.questionId, platform: 'kick', receivedAt: new Date().toISOString() };
    send(socket, { type: 'winner', ...state.winner });
  }
}

const server = createServer(async (req, res) => {
  const url = new URL(req.url || '/', 'https://songai-tiktok-bridge.onrender.com');
  res.setHeader('Content-Type', 'application/json; charset=utf-8');
  if (req.method === 'GET' && url.pathname === '/health') {
    res.writeHead(200); return res.end(JSON.stringify({ ok: true, service: 'songai-tiktok-kick-bridge', activeSessions: sessions.size, kickReady: Boolean(process.env.KICK_CLIENT_ID && process.env.KICK_CLIENT_SECRET) }));
  }
  if (req.method === 'GET' && url.pathname === '/kick/callback') {
    const stateKey = url.searchParams.get('state') || '';
    const code = url.searchParams.get('code') || '';
    const pending = kickOAuthStates.get(stateKey);
    if (!pending || (pending.expiresAt && pending.expiresAt < Date.now())) {
      kickOAuthStates.delete(stateKey);
      res.writeHead(400); return res.end(html('Yetkilendirme oturumu zaman aşımına uğradı. SongAİ Arena uygulamasına dönüp tekrar bağlanın.'));
    }
    kickOAuthStates.delete(stateKey);
    try {
      if (url.searchParams.get('error')) throw new Error('Kick yetkilendirmesi iptal edildi.');
      const body = new URLSearchParams({
        grant_type: 'authorization_code', client_id: process.env.KICK_CLIENT_ID || '',
        client_secret: process.env.KICK_CLIENT_SECRET || '', redirect_uri: KICK_REDIRECT_URI,
        code_verifier: pending.verifier, code
      });
      const tokenResponse = await fetch('https://id.kick.com/oauth/token', {
        method: 'POST', headers: { 'Content-Type': 'application/x-www-form-urlencoded' }, body
      });
      const token = await tokenResponse.json();
      if (!tokenResponse.ok || !token.access_token) throw new Error(token.error_description || 'Kick token alınamadı.');
      const user = await getKickUser(token.access_token);
      await subscribeKickChat(token.access_token, user.user_id);
      pending.session.kick = { userId: String(user.user_id), username: user.name || user.username || '', accessToken: token.access_token, refreshToken: token.refresh_token || '', expiresAt: Date.now() + Number(token.expires_in || 3600) * 1000 };
      console.log('Kick OAuth account linked:', JSON.stringify({ userId: String(user.user_id), username: pending.session.kick.username, sessionId: pending.sessionId || '' }));
      if (pending.sessionId) kickSessions.set(pending.sessionId, pending.session);
      if (pending.socket && pending.socket.readyState === WebSocket.OPEN) {
        send(pending.socket, { type: 'kick_status', connected: true, username: pending.session.kick.username, userId: String(user.user_id) });
      }
      res.writeHead(200); return res.end(html('Kick hesabın SongAİ Arena’ya bağlandı. Artık uygulamaya dönebilirsin.'));
    } catch (error) {
      if (pending.socket && pending.socket.readyState === WebSocket.OPEN) {
        send(pending.socket, { type: 'kick_status', connected: false, error: String(error.message || error) });
      }
      res.writeHead(400); return res.end(html('Kick bağlantısı tamamlanamadı: ' + String(error.message || error)));
    }
  }
  if (req.method === 'POST' && url.pathname === KICK_WEBHOOK_PATH) {
    let raw = '';
    req.setEncoding('utf8');
    for await (const chunk of req) { raw += chunk; if (raw.length > 1024 * 1024) { res.writeHead(413); return res.end('too large'); } }
    try {
      const messageId = req.headers['kick-event-message-id'];
      if (!await verifyKickWebhook(req.headers, raw)) { res.writeHead(401); return res.end('invalid signature'); }
      if (messageId && seenKickEvents.has(messageId)) { res.writeHead(200); return res.end('duplicate'); }
      if (messageId) { seenKickEvents.set(messageId, Date.now()); if (seenKickEvents.size > 5000) seenKickEvents.delete(seenKickEvents.keys().next().value); }
      const eventType = req.headers['kick-event-type'];
      const payload = JSON.parse(raw || '{}');
      if (eventType === 'chat.message.sent') {
        const broadcasterId = String(payload.broadcaster?.user_id || payload.broadcaster_user_id || '');
        const sender = payload.sender || {};
        const content = String(payload.content || '');
        let matched = 0;
        for (const state of kickSessions.values()) {
          if (state.kick?.userId === broadcasterId && state.socket?.readyState === WebSocket.OPEN) {
            matched++;
            finishKickAnswer(state.socket, state, payload);
          }
        }
        console.log('Kick chat webhook received:', JSON.stringify({
          broadcasterId, sender: sender.username || '', content,
          matchedSessions: matched, activeKickSessions: kickSessions.size,
          sessionDiagnostics: [...kickSessions.entries()].map(([sessionId, state]) => ({
            sessionId,
            kickUserId: String(state.kick?.userId || ''),
            socketOpen: state.socket?.readyState === WebSocket.OPEN,
            hasExpectedAnswer: Boolean(state.expectedAnswer),
            questionId: state.questionId || ''
          }))
        }));
      }
      res.writeHead(200); return res.end('ok');
    } catch (error) {
      console.error('Kick webhook error:', error.message);
      res.writeHead(500); return res.end('webhook error');
    }
  }
  res.writeHead(404); res.end(JSON.stringify({ ok: false, error: 'Not found' }));
});

const wss = new WebSocketServer({ server, maxPayload: 16 * 1024 });
wss.on('connection', socket => {
  if (sessions.size >= MAX_CLIENTS) {
    send(socket, { type: 'error', message: 'Sunucu şu anda dolu. Daha sonra tekrar deneyin.' });
    socket.close(1013, 'Server busy'); return;
  }
  let state = { connection: null, username: '', expectedAnswer: '', questionId: '', winner: null, kick: null, socket, sessionId: '' };
  sessions.set(socket, state);
  send(socket, { type: 'status', connected: true, bridge: true });
  socket.on('message', async raw => {
    let data;
    try { data = JSON.parse(raw.toString()); } catch { return send(socket, { type: 'error', message: 'Geçersiz mesaj biçimi.' }); }
    if (data.type === 'kick_resume') {
      const sessionId = String(data.sessionId || '');
      if (!/^[a-f0-9-]{36}$/i.test(sessionId)) return send(socket, { type: 'error', message: 'Geçersiz oturum kimliği.' });
      const saved = kickSessions.get(sessionId);
      if (saved) {
        state = saved;
        state.socket = socket;
        sessions.set(socket, state);
        return send(socket, { type: 'kick_status', connected: Boolean(state.kick), waiting: !Boolean(state.kick), username: state.kick?.username || '', userId: state.kick?.userId || '' });
      }
      state.sessionId = sessionId;
      state.socket = socket;
      kickSessions.set(sessionId, state);
      return send(socket, { type: 'kick_status', connected: false, waiting: true });
    }
    if (data.type === 'kick_auth_start') {
      if (!state.sessionId) return send(socket, { type: 'kick_status', connected: false, error: 'Önce Kick oturumu başlatılmalı.' });
      if (!process.env.KICK_CLIENT_ID || !process.env.KICK_CLIENT_SECRET) return send(socket, { type: 'kick_status', connected: false, error: 'Kick Developer Client ID/Secret sunucuda tanımlı değil.' });
      const stateKey = randomBytes(24).toString('hex');
      const verifier = randomBytes(32).toString('base64url');
      const challenge = createHash('sha256').update(verifier).digest('base64url');
      kickOAuthStates.set(stateKey, { socket, session: state, sessionId: state.sessionId, verifier, createdAt: Date.now(), expiresAt: Date.now() + 10 * 60 * 1000 });
      const params = new URLSearchParams({
        response_type: 'code', client_id: process.env.KICK_CLIENT_ID, redirect_uri: KICK_REDIRECT_URI,
        scope: 'user:read channel:read streamkey:read events:subscribe', code_challenge: challenge, code_challenge_method: 'S256', state: stateKey
      });
      return send(socket, { type: 'kick_auth_url', url: 'https://id.kick.com/oauth/authorize?' + params.toString() });
    }
    if (data.type === 'kick_get_stream_config') {
      if (!state.kick?.accessToken) return send(socket, { type: 'kick_stream_config', ok: false, error: 'Önce Kick hesabını bağlayın.' });
      try {
        const config = await getKickStreamConfig(state.kick.accessToken);
        state.kick.streamUrl = config.url;
        state.kick.streamKey = config.key;
        return send(socket, { type: 'kick_stream_config', ok: true, url: config.url, key: config.key });
      } catch (error) {
        return send(socket, { type: 'kick_stream_config', ok: false, error: String(error.message || error) });
      }
    }
    if (data.type === 'kick_disconnect') {
      state.kick = null;
      if (state.sessionId) kickSessions.delete(state.sessionId);
      state.sessionId = '';
      return send(socket, { type: 'kick_status', connected: false, waiting: false });
    }
    if (data.type === 'connect') {
      const username = String(data.username || '').trim().replace(/^@/, '');
      if (!/^[a-zA-Z0-9._]{2,24}$/.test(username)) return send(socket, { type: 'tiktok_status', connected: false, error: 'Geçerli bir TikTok kullanıcı adı girin.' });
      if (state.connection) { try { await state.connection.disconnect(); } catch {} state.connection = null; }
      state.username = username; state.expectedAnswer = ''; state.questionId = ''; state.winner = null;
      send(socket, { type: 'tiktok_status', connected: false, connecting: true, username });
      const connection = new TikTokLiveConnection(username); state.connection = connection;
      connection.on(ControlEvent.CONNECTED, room => { if (state.connection === connection) send(socket, { type: 'tiktok_status', connected: true, username, roomId: String(room.roomId || '') }); });
      connection.on(ControlEvent.ERROR, error => { if (state.connection === connection) send(socket, { type: 'tiktok_status', connected: false, username, error: String(error?.info || error?.message || 'TikTok bağlantı hatası') }); });
      connection.on(ControlEvent.DISCONNECTED, () => { if (state.connection === connection) send(socket, { type: 'tiktok_status', connected: false, username }); });
      connection.on(WebcastEvent.CHAT, event => {
        if (state.connection !== connection) return;
        const commentUser = event.user?.displayId || event.user?.uniqueId || 'Bilinmeyen';
        const displayName = event.user?.nickname || commentUser;
        const userId = String(event.user?.id || commentUser);
        const content = String(event.content || '').trim();
        send(socket, { type: 'chat', platform: 'tiktok', username: commentUser, displayName, userId, content });
        if (!state.expectedAnswer || state.winner || !content) return;
        if (normalize(content) === normalize(state.expectedAnswer)) {
          state.winner = { username: commentUser, displayName, userId, answer: content, questionId: state.questionId, platform: 'tiktok', receivedAt: new Date().toISOString() };
          send(socket, { type: 'winner', ...state.winner });
        }
      });
      try { await connection.connect(); } catch (error) {
        if (state.connection === connection) send(socket, { type: 'tiktok_status', connected: false, username, error: String(error?.message || error) });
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
      if (state.connection) { try { await state.connection.disconnect(); } catch {} state.connection = null; }
      state.username = '';
      send(socket, { type: 'tiktok_status', connected: false });
    }
  });
  socket.on('close', async () => {
    sessions.delete(socket);
    if (state.sessionId && state.socket === socket) state.socket = null;
    // OAuth state must survive while Android opens the external Kick browser.
    // Do not delete pending Kick authorizations when the app WebSocket pauses.
    for (const [key, pending] of kickOAuthStates) {
      if (pending.socket === socket) pending.socket = null;
    }
    if (state.connection) { try { await state.connection.disconnect(); } catch {} state.connection = null; }
  });
  socket.on('error', error => console.error('WebSocket error:', error.message));
});
server.listen(PORT, '0.0.0.0', () => console.log('SongAI TikTok + Kick bridge listening on port ' + PORT));
process.on('SIGTERM', () => {
  for (const [socket, state] of sessions) { try { state.connection?.disconnect(); } catch {} socket.close(); }
  server.close(() => process.exit(0));
});
