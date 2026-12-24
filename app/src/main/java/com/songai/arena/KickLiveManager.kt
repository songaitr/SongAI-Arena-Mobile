package com.songai.arena

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class KickLiveManager(
    private val onStatus: (Boolean, String?) -> Unit,
    private val onAuthUrl: (String) -> Unit,
    private val onWinner: (String, String, String) -> Unit
) {
    private val client = OkHttpClient.Builder().pingInterval(25, TimeUnit.SECONDS).build()
    private val stopped = AtomicBoolean(true)
    @Volatile private var socket: WebSocket? = null
    @Volatile private var questionId = ""
    @Volatile private var answer = ""
    @Volatile private var winnerSent = false

    fun connect() {
        disconnect()
        stopped.set(false)
        onStatus(false, "Kick sunucusuna bağlanılıyor…")
        val request = Request.Builder().url("wss://songai-tiktok-bridge.onrender.com").build()
        socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (stopped.get()) { webSocket.close(1000, "Stopped"); return }
                webSocket.send(JSONObject().put("type", "kick_auth_start").toString())
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                if (stopped.get()) return
                try {
                    val data = JSONObject(text)
                    when (data.optString("type")) {
                        "kick_auth_url" -> onAuthUrl(data.optString("url"))
                        "kick_status" -> onStatus(data.optBoolean("connected"), data.optString("error").takeIf { it.isNotBlank() && it != "null" })
                        "winner" -> if (!winnerSent && data.optString("platform") == "kick") {
                            winnerSent = true
                            onWinner(data.optString("username"), data.optString("displayName", data.optString("username")), data.optString("answer", answer))
                        }
                        "error" -> onStatus(false, data.optString("message"))
                    }
                } catch (_: Exception) { onStatus(false, "Kick sunucusundan gelen veri okunamadı.") }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (!stopped.get()) onStatus(false, t.message ?: "Kick sunucusuna bağlanılamadı.")
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (!stopped.get()) onStatus(false, "Kick bağlantısı kapandı.")
            }
        })
    }

    fun setQuestion(id: String, correctAnswer: String) {
        if (questionId != id) winnerSent = false
        questionId = id
        answer = correctAnswer.trim()
        socket?.send(JSONObject().put("type", "set_answer").put("questionId", id).put("answer", answer).toString())
    }

    fun disconnect() {
        stopped.set(true)
        try {
            socket?.send(JSONObject().put("type", "kick_disconnect").toString())
            socket?.close(1000, "User disconnected")
        } catch (_: Exception) {}
        socket = null
        onStatus(false, "Kick bağlantısı durduruldu.")
    }

    fun close() {
        disconnect()
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }
}
