import http from "node:http";
import { WebSocketServer } from "ws";
import { TikTokLiveConnection, WebcastEvent, ControlEvent } from "tiktok-live-connector";

const PORT = 8765;
const HOST = "127.0.0.1";
const usernameArg = process.argv.slice(2).find(v => !v.startsWith("--"));
const uniqueId = (usernameArg || "").replace(/^@/, "").trim();

if (!uniqueId) {
  console.error("Kullanim: npm start -- @TikTokKullaniciAdi");
  process.exit(2);
}

let live = null;
let activeQuestionId = null;
let correctAnswer = "";
let winnerSent = false;
let liveConnected = false;

const normalize = value => String(value ?? "")
  .normalize("NFKC")
  .toLocaleLowerCase("tr-TR")
  .replace(/[^\p{L}\p{N}]/gu, "");

const server = http.createServer((req, res) => {
  res.setHeader("Content-Type", "application/json; charset=utf-8");

  if (req.method === "GET" && req.url === "/health") {
    res.writeHead(200);
    res.end(JSON.stringify({ ok: true, liveConnected, username: uniqueId }));
    return;
  }

  if (req.method === "POST" && req.url === "/shutdown") {
    res.writeHead(200);
    res.end(JSON.stringify({ ok: true, message: "SongAI bridge shutting down" }));
    setTimeout(shutdown, 150);
    return;
  }

  if (req.method === "POST" && req.url === "/answer") {
    let body = "";
    req.on("data", chunk => {
      body += chunk;
      if (body.length > 16384) req.destroy();
    });
    req.on("end", () => {
      try {
        const data = JSON.parse(body || "{}");
        const nextId = String(data.questionId ?? "");
        const nextAnswer = String(data.answer ?? "").trim();
        if (!nextId || !nextAnswer) {
          res.writeHead(400);
          res.end(JSON.stringify({ ok: false, error: "questionId ve answer gerekli" }));
          return;
        }
        if (nextId !== activeQuestionId) winnerSent = false;
        activeQuestionId = nextId;
        correctAnswer = nextAnswer;
        res.writeHead(200);
        res.end(JSON.stringify({ ok: true, questionId: activeQuestionId }));
      } catch {
        res.writeHead(400);
        res.end(JSON.stringify({ ok: false, error: "Gecersiz JSON" }));
      }
    });
    return;
  }

  res.writeHead(404);
  res.end(JSON.stringify({ ok: false, error: "Not found" }));
});

const wss = new WebSocketServer({ server });
function broadcast(payload) {
  const message = JSON.stringify(payload);
  for (const client of wss.clients) {
    if (client.readyState === 1) client.send(message);
  }
}
wss.on("connection", socket => {
  socket.send(JSON.stringify({
    type: "status",
    connected: liveConnected,
    error: liveConnected ? "" : "Termux köprüsü açık; TikTok LIVE bağlantısı bekleniyor"
  }));
});

function setLiveStatus(connected, error = "") {
  liveConnected = connected;
  broadcast({ type: "tiktok_status", connected, error });
  console.log(connected ? "TikTok LIVE baglandi." : `TikTok LIVE baglantisi yok: ${error}`);
}

server.listen(PORT, HOST, async () => {
  console.log(`SongAI Termux koprusu http://${HOST}:${PORT} adresinde.`);
  console.log(`TikTok LIVE kullanicisi: @${uniqueId}`);
  try {
    live = new TikTokLiveConnection(uniqueId);
    live.on(WebcastEvent.CHAT, data => {
      const user = data?.user ?? {};
      const username = user.uniqueId || user.unique_id || "Bilinmeyen";
      const displayName = user.nickname || username;
      const content = data?.comment || "";
      broadcast({ type: "chat", username, displayName, content });

      if (!winnerSent && activeQuestionId && correctAnswer &&
          normalize(content) === normalize(correctAnswer)) {
        winnerSent = true;
        broadcast({
          type: "winner",
          username,
          displayName,
          nickname: displayName,
          answer: correctAnswer,
          questionId: activeQuestionId
        });
        console.log(`DOGRU CEVAP: @${username} — ${correctAnswer}`);
      }
    });
    live.on(ControlEvent.DISCONNECTED, () => setLiveStatus(false, "TikTok bağlantısı kesildi"));
    live.on(ControlEvent.ERROR, error => setLiveStatus(false, error?.message || "TikTok bağlantı hatası"));
    await live.connect();
    setLiveStatus(true);
  } catch (error) {
    setLiveStatus(false, error?.message || String(error));
    console.error("TikTok LIVE baglantisi kurulamadi:", error);
  }
});

async function shutdown() {
  try { await live?.disconnect(); } catch {}
  server.close(() => process.exit(0));
  setTimeout(() => process.exit(0), 1500).unref();
}
process.on("SIGINT", shutdown);
process.on("SIGTERM", shutdown);
