package com.songai.arena

import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class TikTokBridgeClient(
    private val onStatus: (Boolean, String?) -> Unit,
    private val onWinner: (String, String, String) -> Unit,
    private val onChat: ((String, String) -> Unit)? = null
) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private var socket: WebSocket? = null

    fun connect() {
        val request = Request.Builder()
            .url("ws://127.0.0.1:8765")
            .build()

        socket = http.newWebSocket(request, object : WebSocketListener() {

            override fun onOpen(webSocket: WebSocket, response: Response) {
                onStatus(true, null)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                try {
                    val json = JSONObject(text)

                    when (json.optString("type")) {
                        "status" -> onStatus(
                            json.optBoolean("connected"),
                            json.optString("error").ifBlank { null }
                        )

                        "tiktok_status" -> onStatus(
                            json.optBoolean("connected"),
                            json.optString("error").ifBlank { null }
                        )

                        "winner" -> {
                            val username = json.optString("username", "Bilinmeyen")
                            val displayName = json.optString("displayName")
                                .ifBlank { json.optString("nickname") }
                                .ifBlank { username }
                            val answer = json.optString("answer", "")

                            onWinner(username, displayName, answer)
                        }

                        "chat" -> onChat?.invoke(
                            json.optString("username", "Bilinmeyen"),
                            json.optString("content", "")
                        )
                    }
                } catch (_: Exception) {
                    // Bozuk mesajları yok say.
                }
            }

            override fun onFailure(
                webSocket: WebSocket,
                t: Throwable,
                response: Response?
            ) {
                onStatus(false, t.message ?: "Köprü bağlantısı kurulamadı")
            }

            override fun onClosed(
                webSocket: WebSocket,
                code: Int,
                reason: String
            ) {
                onStatus(false, reason.ifBlank { "Bağlantı kapandı" })
            }
        })
    }

    fun sendQuestion(
        questionId: String,
        answer: String,
        callback: (Boolean, String?) -> Unit = { _, _ -> }
    ) {
        val body = JSONObject()
            .put("questionId", questionId)
            .put("answer", answer)
            .toString()
            .toRequestBody(
                "application/json; charset=utf-8".toMediaType()
            )

        val request = Request.Builder()
            .url("http://127.0.0.1:8765/answer")
            .post(body)
            .build()

        http.newCall(request).enqueue(object : Callback {

            override fun onFailure(call: Call, e: IOException) {
                callback(false, e.message)
            }

            override fun onResponse(call: Call, response: Response) {
                response.use {
                    callback(
                        it.isSuccessful,
                        if (it.isSuccessful) null else "HTTP ${it.code}"
                    )
                }
            }
        })
    }

    fun stopServer(callback: (Boolean, String?) -> Unit = { _, _ -> }) {
        val request = Request.Builder()
            .url("http://127.0.0.1:8765/shutdown")
            .post(ByteArray(0).toRequestBody(null))
            .build()
        http.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                callback(false, e.message ?: "Köprüye ulaşılamadı")
            }
            override fun onResponse(call: Call, response: Response) {
                response.use { callback(it.isSuccessful, if (it.isSuccessful) null else "HTTP ${it.code}") }
            }
        })
    }

    fun disconnect() {
        socket?.close(1000, "SongAI Arena bağlantısı kapatıldı")
        socket = null
    }

    fun close() {
        disconnect()
        http.dispatcher.executorService.shutdown()
        http.connectionPool.evictAll()
    }
}
