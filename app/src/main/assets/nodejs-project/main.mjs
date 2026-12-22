import http from 'node:http';
import { randomUUID, timingSafeEqual } from 'node:crypto';
import { TikTokLiveConnection, WebcastEvent, ControlEvent } from 'tiktok-live-connector';

const PORT = Number(process.argv[3] || 38177);
const TOKEN = process.argv[2] || '';
const clients = new Set();
let connection = null;
let reconnectTimer = null;
let reconnectAttempts = 0;

function authorized(req) {
  const supplied = req.headers.authorization || '';
  const expected = `Bearer ${TOKEN}`;
  const a = Buffer.from(supplied);
  const b = Buffer.from(expected);
  return TOKEN.length > 0 && a.length === b.length && timingSafeEqual(a, b);
}

function publish(payload) {
  const line = `data: ${JSON.stringify(payload)}\n\n`;
  for (const response of clients) {
    try { response.write(line); } catch { clients.delete(response); }
  }
}

function sendJson(res, status, body) {
  res.writeHead(status, { 'content-type': 'application/json; charset=utf-8' });
  res.end(JSON.stringify(body));
}

async function readBody(req) {
  let raw = '';
  for await (const chunk of req) {
    raw += chunk;
    if (raw.length > 4096) throw new Error('İstek çok büyük');
  }
  return raw ? JSON.parse(raw) : {};
}

async function disconnect() {
  const old = connection;
  connection = null;
  if (reconnectTimer) clearTimeout(reconnectTimer);
  reconnectTimer = null;
  reconnectAttempts = 0;
  if (old) {
    try { await old.disconnect(); } catch {}
  }
}

function scheduleReconnect(current) {
  if (connection !== current || reconnectTimer) return;
  if (reconnectAttempts >= 3) {
    publish({ type: 'status', state: 'error', message: 'TikTok bağlantısı 3 denemeden sonra kurulamadı. Yeniden bağlanmayı deneyin.' });
    return;
  }
  reconnectAttempts += 1;
  const waitMs = reconnectAttempts * 5000;
  publish({ type: 'status', state: 'reconnecting', message: `LIVE bağlantısı kesildi; ${Math.round(waitMs / 1000)} saniye sonra yeniden deneniyor (${reconnectAttempts}/3)` });
  reconnectTimer = setTimeout(async () => {
    reconnectTimer = null;
    if (connection !== current) return;
    try {
      const state = await current.connect();
      reconnectAttempts = 0;
      publish({ type: 'status', state: 'connected', message: 'TikTok LIVE bağlantısı yeniden kuruldu', roomId: state.roomId });
    } catch (error) {
      publish({ type: 'status', state: 'error', message: `Yeniden bağlantı denemesi başarısız: ${error?.message || error}` });
      scheduleReconnect(current);
    }
  }, waitMs);
}

const server = http.createServer(async (req, res) => {
  if (!authorized(req)) return sendJson(res, 401, { ok: false, error: 'Yetkisiz istek' });

  if (req.method === 'GET' && req.url === '/health') {
    return sendJson(res, 200, { ok: true, runtime: process.versions.node });
  }

  if (req.method === 'GET' && req.url === '/events') {
    res.writeHead(200, {
      'content-type': 'text/event-stream',
      'cache-control': 'no-cache, no-transform',
      connection: 'keep-alive'
    });
    res.write(': SongAI Arena event stream\n\n');
    clients.add(res);
    req.on('close', () => clients.delete(res));
    return;
  }

  if (req.method === 'POST' && req.url === '/disconnect') {
    await disconnect();
    publish({ type: 'status', state: 'disconnected', message: 'TikTok bağlantısı kapatıldı' });
    return sendJson(res, 200, { ok: true });
  }

  if (req.method === 'POST' && req.url === '/connect') {
    let candidate = null;
    try {
      const body = await readBody(req);
      const username = String(body.username || '').trim().replace(/^@/, '');
      if (!/^[a-zA-Z0-9._]{2,24}$/.test(username)) {
        return sendJson(res, 400, { ok: false, error: 'Geçerli bir TikTok kullanıcı adı girin' });
      }

      await disconnect();
      reconnecting = false;
      const current = new TikTokLiveConnection(username, {
        processInitialData: false,
        fetchRoomInfoOnConnect: true
      });
      candidate = current;
      connection = current;

      current.on(WebcastEvent.CHAT, (event) => {
        const user = event.user?.uniqueId || event.user?.displayId || event.user?.nickname || '';
        const comment = event.comment ?? event.content ?? '';
        if (user && comment) {
          publish({
            type: 'comment',
            username: String(user),
            text: String(comment),
            eventId: randomUUID(),
            receivedAt: Date.now()
          });
        }
      });

      current.on(ControlEvent.ERROR, ({ info, exception } = {}) => {
        publish({ type: 'status', state: 'error', message: String(info || exception?.message || 'TikTok bağlantı hatası') });
      });
      current.on(ControlEvent.DISCONNECTED, () => {
        if (connection === current) scheduleReconnect(current);
      });

      publish({ type: 'status', state: 'connecting', message: `@${username} yayınına bağlanılıyor` });
      const state = await current.connect();
      if (connection !== current) {
        try { await current.disconnect(); } catch {}
        return sendJson(res, 409, { ok: false, error: 'Bağlantı isteği iptal edildi' });
      }
      publish({ type: 'status', state: 'connected', message: `@${username} LIVE bağlantısı kuruldu`, roomId: state.roomId });
      return sendJson(res, 200, { ok: true, roomId: state.roomId });
    } catch (error) {
      if (reconnectTimer) clearTimeout(reconnectTimer);
      reconnectTimer = null;
      reconnectAttempts = 0;
      if (candidate) {
        try { await candidate.disconnect(); } catch {}
      }
      if (connection === candidate) connection = null;
      const message = String(error?.message || error);
      publish({ type: 'status', state: 'error', message });
      return sendJson(res, 502, { ok: false, error: message });
    }
  }

  return sendJson(res, 404, { ok: false, error: 'Bulunamadı' });
});

server.listen(PORT, '127.0.0.1', () => {
  console.log(`SongAI LIVE bridge listening on 127.0.0.1:${PORT}`);
});
