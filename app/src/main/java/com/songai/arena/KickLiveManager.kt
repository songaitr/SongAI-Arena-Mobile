package com.songai.arena

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class KickLiveManager(
    context: Context,
    private val onStatus: (Boolean, String?) -> Unit,
    private val onAuthUrl: (String) -> Unit,
    private val onChat: (String, String) -> Unit,
    private val onWinner: (String, String, String) -> Unit,
    private val onStreamConfig: (String, String) -> Unit
) {
    private val prefs = context.applicationContext.getSharedPreferences("songai_kick_session", Context.MODE_PRIVATE)
    private val client = OkHttpClient.Builder().pingInterval(20, TimeUnit.SECONDS).build()
    private val scheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor()
    private val stopped = AtomicBoolean(true)
    @Volatile private var socket: WebSocket? = null
    @Volatile private var sessionId = prefs.getString("session_id", "") ?: ""
    @Volatile private var authRequested = false
    @Volatile private var authInFlight = false
    @Volatile private var reconnectDelay = 2L
    @Volatile private var questionId = prefs.getString("question_id", "") ?: ""
    @Volatile private var answer = prefs.getString("answer", "") ?: ""
    @Volatile private var winnerSent = false

    fun connect() {
        if (!stopped.get() && socket != null) return
        if (sessionId.isBlank()) {
            sessionId = UUID.randomUUID().toString()
            prefs.edit().putString("session_id", sessionId).apply()
        }
        authRequested = true
        authInFlight = false
        reconnectDelay = 2L
        stopped.set(false)
        onStatus(false, "Kick sunucusuna bağlanılıyor…")
        openSocket()
    }

    private fun openSocket() {
        if (stopped.get()) return
        val request = Request.Builder().url("wss://songai-tiktok-bridge.onrender.com").build()
        socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (stopped.get()) { webSocket.close(1000, "Stopped"); return }
                reconnectDelay = 2L
                webSocket.send(JSONObject().put("type", "kick_resume").put("sessionId", sessionId).toString())
                if (answer.isNotBlank()) {
                    webSocket.send(JSONObject().put("type", "set_answer").put("questionId", questionId).put("answer", answer).toString())
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (stopped.get()) return
                try {
                    val data = JSONObject(text)
                    when (data.optString("type")) {
                        "kick_auth_url" -> onAuthUrl(data.optString("url"))
                        "kick_stream_config" -> {
                            if (data.optBoolean("ok")) onStreamConfig(data.optString("url"), data.optString("key"))
                            else onStatus(false, data.optString("error", "Kick yayın bilgileri alınamadı."))
                        }
                        "kick_status" -> {
                            val connected = data.optBoolean("connected")
                            if (connected) {
                                authRequested = false
                                authInFlight = false
                            } else if (data.optBoolean("waiting") && authRequested && !authInFlight) {
                                authInFlight = true
                                webSocket.send(JSONObject().put("type", "kick_auth_start").toString())
                            }
                            onStatus(connected, data.optString("error").takeIf { it.isNotBlank() && it != "null" })
                        }
                        "chat" -> if (data.optString("platform") == "kick") {
                            onChat(data.optString("username"), data.optString("content"))
                        }
                        "winner" -> if (!winnerSent && data.optString("platform") == "kick") {
                            winnerSent = true
                            onWinner(data.optString("username"), data.optString("displayName", data.optString("username")), data.optString("answer", answer))
                        }
                        "error" -> onStatus(false, data.optString("message"))
                    }
                } catch (_: Exception) {
                    onStatus(false, "Kick sunucusundan gelen veri okunamadı.")
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (!stopped.get()) {
                    onStatus(false, "Kick sunucusu bağlantısı kesildi; yeniden bağlanılıyor…")
                    scheduleReconnect()
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (!stopped.get()) {
                    onStatus(false, "Kick bağlantısı kesildi; yeniden bağlanılıyor…")
                    scheduleReconnect()
                }
            }
        })
    }

    private fun scheduleReconnect() {
        if (stopped.get()) return
        val wait = reconnectDelay
        reconnectDelay = (reconnectDelay * 2).coerceAtMost(30L)
        scheduler.schedule({ if (!stopped.get()) openSocket() }, wait, TimeUnit.SECONDS)
    }

    fun requestStreamConfig() {
        socket?.send(JSONObject().put("type", "kick_get_stream_config").toString())
    }

    fun setQuestion(id: String, correctAnswer: String) {
        if (questionId != id) winnerSent = false
        questionId = id
        answer = correctAnswer.trim()
        prefs.edit().putString("question_id", questionId).putString("answer", answer).apply()
        socket?.send(JSONObject().put("type", "set_answer").put("questionId", id).put("answer", answer).toString())
    }

    private fun disconnectInternal(notify: Boolean, tellServer: Boolean) {
        stopped.set(true)
        try {
            if (tellServer) socket?.send(JSONObject().put("type", "kick_disconnect").toString())
            socket?.close(1000, if (tellServer) "User disconnected" else "Activity stopped; resume session")
        } catch (_: Exception) {}
        socket = null
        if (notify) onStatus(false, "Kick bağlantısı durduruldu.")
    }

    fun disconnect() {
        disconnectInternal(true, true)
        sessionId = ""
        authRequested = false
        authInFlight = false
        prefs.edit().remove("session_id").remove("question_id").remove("answer").apply()
    }

    fun close() {
        // Activity disposal/background lifecycle must not revoke the Kick session.
        disconnectInternal(false, false)
        scheduler.shutdownNow()
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }
}
