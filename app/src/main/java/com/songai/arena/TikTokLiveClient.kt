package com.songai.arena

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.content.res.AssetManager
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Starts the embedded Node runtime and consumes its authenticated local SSE
 * stream. The Node process and TikTok connector live inside this APK; no
 * Termux installation or user-operated server is required.
 */
class TikTokLiveClient(
    context: Context,
    private val onStatus: (String) -> Unit,
    private val onComment: (LiveCommentEvent) -> Unit
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val token = UUID.randomUUID().toString()
    private val runtimeStarted = AtomicBoolean(false)
    @Volatile private var runtimeFailure: String? = null
    private val closed = AtomicBoolean(false)
    @Volatile private var eventConnection: HttpURLConnection? = null
    @Volatile private var eventThread: Thread? = null

    fun connect(username: String) {
        val clean = username.trim().removePrefix("@")
        if (clean.isBlank()) {
            postStatus("TikTok kullanıcı adı girilmedi")
            return
        }
        closed.set(false)
        thread(name = "songai-live-connect") {
            try {
                ensureRuntime()
                waitForBridge()
                startEventStream()
                val result = request("/connect", "POST", JSONObject().put("username", clean).toString())
                if (!result.optBoolean("ok")) throw IllegalStateException(result.optString("error", "Bağlantı kurulamadı"))
                postStatus("@$clean TikTok LIVE bağlantısı kuruldu")
            } catch (error: Exception) {
                postStatus("TikTok bağlantı hatası: ${error.message ?: "bilinmeyen hata"}")
            }
        }
    }

    fun disconnect() {
        closed.set(true)
        eventConnection?.disconnect()
        eventThread?.interrupt()
        eventConnection = null
        thread(name = "songai-live-disconnect") {
            try { request("/disconnect", "POST", "{}") } catch (_: Exception) { }
            postStatus("TikTok bağlantısı kapatıldı")
        }
    }

    private fun ensureRuntime() {
        if (!runtimeStarted.compareAndSet(false, true)) {
            runtimeFailure?.let { throw IllegalStateException(it) }
            return
        }
        try {
            val nodeDir = File(appContext.filesDir, "nodejs-project")
            val versionCode = appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionCode
            val runtimePrefs = appContext.getSharedPreferences("songai_node_runtime", Context.MODE_PRIVATE)
            if (runtimePrefs.getInt("assets_version", -1) != versionCode || !File(nodeDir, "main.mjs").exists()) {
                if (nodeDir.exists()) nodeDir.deleteRecursively()
                copyAssetFolder(appContext.assets, "nodejs-project", nodeDir)
                runtimePrefs.edit().putInt("assets_version", versionCode).apply()
            }
            val cache = appContext.cacheDir
            val args = arrayOf("node", File(nodeDir, "main.mjs").absolutePath, token)
            thread(name = "songai-node-runtime") {
                try {
                    val exitCode = NodeRuntime.start(args, appContext.filesDir.absolutePath, cache.absolutePath, nodeDir.absolutePath)
                    val message = "Yerleşik LIVE motoru durdu (kod: $exitCode). Uygulamayı yeniden başlatın."
                    runtimeFailure = message
                    if (!closed.get()) postStatus(message)
                } catch (error: Throwable) {
                    val message = "Yerleşik LIVE motoru başlatılamadı: ${error.message}. Uygulamayı yeniden başlatın."
                    runtimeFailure = message
                    postStatus(message)
                }
            }
        } catch (error: Throwable) {
            val message = "Yerleşik LIVE motoru hazırlanamadı: ${error.message}"
            runtimeFailure = message
            throw error
        }
    }

    private fun waitForBridge() {
        var lastError: Exception? = null
        repeat(40) {
            if (closed.get()) throw IllegalStateException("Bağlantı iptal edildi")
            runtimeFailure?.let { throw IllegalStateException(it) }
            try {
                val response = request("/health", "GET")
                if (response.optBoolean("ok")) return
            } catch (error: Exception) {
                lastError = error
            }
            Thread.sleep(500)
        }
        throw IllegalStateException("Yerleşik LIVE motoru yanıt vermiyor", lastError)
    }

    private fun startEventStream() {
        eventThread?.takeIf { it.isAlive }?.join(1000)
        if (eventThread?.isAlive == true) throw IllegalStateException("Önceki yorum akışı kapanmadı")
        val ready = CountDownLatch(1)
        eventThread = thread(name = "songai-live-events") {
            var connection: HttpURLConnection? = null
            try {
                val opened = (URL("http://127.0.0.1:$PORT/events").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000
                    readTimeout = 0
                    setRequestProperty("Authorization", "Bearer $token")
                }
                connection = opened
                if (opened.responseCode != 200) throw IllegalStateException("Yorum akışı HTTP ${opened.responseCode}")
                eventConnection = opened
                ready.countDown()
                opened.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                    while (!closed.get()) {
                        val line = reader.readLine() ?: break
                        if (line.startsWith("data: ")) handleEvent(JSONObject(line.removePrefix("data: ")))
                    }
                }
            } catch (error: Exception) {
                ready.countDown()
                if (!closed.get()) postStatus("LIVE yorum akışı kesildi: ${error.message}")
            } finally {
                connection?.disconnect()
                eventConnection = null
            }
        }
        if (!ready.await(10, TimeUnit.SECONDS) || eventConnection == null) {
            throw IllegalStateException("LIVE yorum akışı başlatılamadı")
        }
    }

    private fun handleEvent(event: JSONObject) {
        when (event.optString("type")) {
            "status" -> postStatus(event.optString("message", event.optString("state")))
            "comment" -> {
                val username = event.optString("username")
                val text = event.optString("text")
                if (username.isNotBlank() && text.isNotBlank()) {
                    val timestamp = event.optLong("receivedAt", System.currentTimeMillis())
                    onComment(LiveCommentEvent(username, text, timestamp))
                }
            }
        }
    }

    private fun request(path: String, method: String, body: String? = null): JSONObject {
        val connection = (URL("http://127.0.0.1:$PORT$path").openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 10000
            readTimeout = 15000
            setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
        }
        return try {
            val stream = if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream
            val text = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            JSONObject(text)
        } finally {
            connection.disconnect()
        }
    }

    private fun postStatus(message: String) = mainHandler.post { onStatus(message) }

    private fun copyAssetFolder(manager: AssetManager, assetPath: String, destination: File) {
        destination.mkdirs()
        val children = manager.list(assetPath) ?: emptyArray()
        if (children.isEmpty()) {
            manager.open(assetPath).use { input ->
                destination.outputStream().use { output -> input.copyTo(output) }
            }
        } else {
            children.forEach { child ->
                copyAssetFolder(manager, "$assetPath/$child", File(destination, child))
            }
        }
    }

    companion object {
        private const val PORT = 38177
    }
}
