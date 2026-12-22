package com.songai.arena

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Connects the Android app to the SongAI cloud bridge.
 * The UI callbacks and question/winner behavior remain unchanged.
 */
class TikTokLiveManager(
    private val onStatus: (Boolean, String?) -> Unit,
    private val onWinner: (String, String, String) -> Unit,
    private val onChat: ((String, String) -> Unit)? = null
) {
    private val client = OkHttpClient.Builder()
        .pingInterval(25, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()
    private val stopped = AtomicBoolean(true)

    @Volatile private var socket: WebSocket? = null
    @Volatile private var activeQuestionId: String = ""
    @Volatile private var correctAnswer: String = ""
    @Volatile private var winnerSent: Boolean = false
    @Volatile private var activeUsername: String = ""

    fun connect(username: String) {
        disconnect()
        stopped.set(false)
        activeUsername = username.trim().removePrefix("@")
        onStatus(false, "SongAİ sunucusuna bağlanılıyor…")
        val request = Request.Builder()
            .url("wss://songai-tiktok-bridge.onrender.com")
            .build()
        socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (stopped.get()) {
                    webSocket.close(1000, "Stopped")
                    return
                }
                webSocket.send(JSONObject().put("type", "connect").put("username", activeUsername).toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (stopped.get()) return
                try {
                    val data = JSONObject(text)
                    when (data.optString("type")) {
                        "status" -> {
                            if (data.optBoolean("connected")) {
                                onStatus(false, "TikTok hesabı bağlanıyor…")
                            }
                        }
                        "tiktok_status" -> {
                            val connected = data.optBoolean("connected")
                            val error = data.optString("error").takeIf { it.isNotBlank() && it != "null" }
                            onStatus(connected, error ?: if (connected) null else if (data.optBoolean("connecting")) "TikTok LIVE bağlantısı kuruluyor…" else "TikTok LIVE bağlantısı kesildi.")
                        }
                        "chat" -> {
                            val usernameFromComment = data.optString("username", "Bilinmeyen")
                            val displayName = data.optString("displayName", usernameFromComment)
                            val content = data.optString("content")
                            onChat?.invoke(usernameFromComment, content)
                            val answer = correctAnswer
                            if (!winnerSent && activeQuestionId.isNotBlank() && answer.isNotBlank() &&
                                normalize(content) == normalize(answer)) {
                                synchronized(this@TikTokLiveManager) {
                                    if (!winnerSent && normalize(content) == normalize(correctAnswer)) {
                                        winnerSent = true
                                        onWinner(usernameFromComment, displayName, correctAnswer)
                                    }
                                }
                            }
                        }
                        "winner" -> {
                            // Server winner is authoritative; local matching is a fallback.
                            if (!winnerSent) {
                                winnerSent = true
                                onWinner(
                                    data.optString("username", "Bilinmeyen"),
                                    data.optString("displayName", data.optString("username", "Bilinmeyen")),
                                    data.optString("answer", correctAnswer)
                                )
                            }
                        }
                        "error" -> onStatus(false, data.optString("message", "Sunucu hatası"))
                    }
                } catch (_: Exception) {
                    onStatus(false, "Sunucudan gelen veri okunamadı.")
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (!stopped.get()) onStatus(false, t.message ?: "SongAİ sunucusuna bağlanılamadı.")
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (!stopped.get()) onStatus(false, "Sunucu bağlantısı kapandı.")
            }
        })
    }

    fun setQuestion(questionId: String, answer: String) {
        synchronized(this) {
            if (activeQuestionId != questionId) winnerSent = false
            activeQuestionId = questionId
            correctAnswer = answer.trim()
        }
        socket?.send(
            JSONObject()
                .put("type", "set_answer")
                .put("questionId", questionId)
                .put("answer", answer.trim())
                .toString()
        )
    }

    fun disconnect() {
        stopped.set(true)
        try {
            socket?.send(JSONObject().put("type", "disconnect").toString())
            socket?.close(1000, "User disconnected")
        } catch (_: Exception) {
        }
        socket = null
        activeUsername = ""
        onStatus(false, "TikTok bağlantısı durduruldu.")
    }

    fun close() {
        disconnect()
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }

    private fun normalize(value: String): String =
        value.trim()
            .lowercase(java.util.Locale.forLanguageTag("tr-TR"))
            .replace("ı", "i")
            .filter { it.isLetterOrDigit() }
}
