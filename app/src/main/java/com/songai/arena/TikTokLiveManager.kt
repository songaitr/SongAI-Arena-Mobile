package com.songai.arena

import io.github.jwdeveloper.tiktok.client.TikTokLive
import io.github.jwdeveloper.tiktok.api.live.LiveClient
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * TikTok LIVE comments are received directly inside the Android application.
 * No shell, Termux installation, external Node process or local bridge is used.
 */
class TikTokLiveManager(
    private val onStatus: (Boolean, String?) -> Unit,
    private val onWinner: (String, String, String) -> Unit,
    private val onChat: ((String, String) -> Unit)? = null
) {
    private val executor = Executors.newSingleThreadExecutor()
    private val stopped = AtomicBoolean(true)

    @Volatile private var liveClient: LiveClient? = null
    @Volatile private var activeQuestionId: String = ""
    @Volatile private var correctAnswer: String = ""
    @Volatile private var winnerSent: Boolean = false

    fun connect(username: String) {
        disconnect()
        stopped.set(false)
        onStatus(false, "TikTok LIVE bağlantısı kuruluyor…")

        executor.execute {
            try {
                val client = TikTokLive.newClient(username)
                    .onConnecting { _, _ ->
                        if (!stopped.get()) onStatus(false, "TikTok LIVE sunucusuna bağlanılıyor…")
                    }
                    .onConnected { _, _ ->
                        if (!stopped.get()) onStatus(true, null)
                    }
                    .onDisconnected { _, event ->
                        if (!stopped.get()) {
                            onStatus(false, event.reason?.toString()?.takeIf { it.isNotBlank() }
                                ?: "TikTok bağlantısı kesildi.")
                        }
                    }
                    .onError { _, event ->
                        if (!stopped.get()) {
                            onStatus(false, event.exception?.message ?: "TikTok bağlantı hatası.")
                        }
                    }
                    .onComment { _, event ->
                        if (stopped.get()) return@onComment
                        val user = event.user
                        val usernameFromComment = user.name?.takeIf { it.isNotBlank() } ?: "Bilinmeyen"
                        val displayName = user.profileName?.takeIf { it.isNotBlank() } ?: usernameFromComment
                        val comment = event.text.orEmpty()

                        onChat?.invoke(usernameFromComment, comment)

                        val answer = correctAnswer
                        if (!winnerSent && activeQuestionId.isNotBlank() && answer.isNotBlank() &&
                            normalize(comment) == normalize(answer)
                        ) {
                            synchronized(this) {
                                if (!winnerSent && normalize(comment) == normalize(correctAnswer)) {
                                    winnerSent = true
                                    onWinner(usernameFromComment, displayName, correctAnswer)
                                }
                            }
                        }
                    }
                    .build()

                liveClient = client
                if (!stopped.get()) {
                    client.connect()
                } else {
                    client.disconnect()
                }
            } catch (error: Throwable) {
                if (!stopped.get()) {
                    onStatus(false, error.message ?: "TikTok LIVE bağlantısı kurulamadı.")
                }
            }
        }
    }

    fun setQuestion(questionId: String, answer: String) {
        synchronized(this) {
            if (activeQuestionId != questionId) winnerSent = false
            activeQuestionId = questionId
            correctAnswer = answer.trim()
        }
    }

    fun disconnect() {
        stopped.set(true)
        try {
            liveClient?.disconnect()
        } catch (_: Exception) {
        }
        liveClient = null
        onStatus(false, "TikTok bağlantısı durduruldu.")
    }

    fun close() {
        disconnect()
        executor.shutdownNow()
    }

    private fun normalize(value: String): String =
        value.trim()
            .normalizeTurkish()
            .lowercase(java.util.Locale.forLanguageTag("tr-TR"))
            .filter { it.isLetterOrDigit() }

    private fun String.normalizeTurkish(): String =
        java.text.Normalizer.normalize(this, java.text.Normalizer.Form.NFKC)
}
