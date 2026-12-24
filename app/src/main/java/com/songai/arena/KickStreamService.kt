package com.songai.arena

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.graphics.Shader
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.view.Surface
import androidx.core.app.NotificationCompat
import com.pedro.common.ConnectChecker
import com.pedro.encoder.input.sources.audio.NoAudioSource
import com.pedro.encoder.input.sources.video.VideoSource
import com.pedro.library.generic.GenericStream
import kotlinx.coroutines.*

object ArenaStreamState {
    @Volatile var question = "SongAİ Arena"
    @Volatile var category = "CANLI YARIŞMA"
    @Volatile var seconds = 30
    @Volatile var announcement = "CEVABINIZI YORUMLARA YAZIN!"
    @Volatile var winner = ""
    @Volatile var answer = ""
    @Volatile var reveal = false
}

private class ArenaCanvasSource : VideoSource() {
    @Volatile private var running = false
    private var job: Job? = null
    @Volatile private var surface: Surface? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val renderScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun create(width: Int, height: Int, fps: Int, rotation: Int) = true

    @Synchronized
    override fun start(surfaceTexture: SurfaceTexture) {
        // RootEncoder may recreate its input Surface when the app changes lifecycle/state.
        // Always bind the newest SurfaceTexture, even if the render loop is already active.
        surfaceTexture.setDefaultBufferSize(width, height)
        val replacement = Surface(surfaceTexture)
        val previous = surface
        surface = replacement
        if (previous != null && previous !== replacement) {
            try { previous.release() } catch (_: Exception) {}
        }
        if (running) return
        running = true
        job = renderScope.launch {
            val interval = (1000L / fps.coerceAtLeast(1)).coerceAtLeast(1L)
            while (isActive && running) {
                var canvas: Canvas? = null
                try {
                    val target = surface
                    if (target != null && target.isValid) {
                        canvas = target.lockCanvas(null)
                        if (canvas != null) drawScene(canvas, width, height)
                    }
                } catch (error: Exception) {
                    android.util.Log.e("SongAI-Kick", "Arena frame render failed", error)
                } finally {
                    if (canvas != null) {
                        try { surface?.unlockCanvasAndPost(canvas) } catch (error: Exception) {
                            android.util.Log.e("SongAI-Kick", "Arena frame post failed", error)
                        }
                    }
                }
                delay(interval)
            }
        }
    }

    private fun drawScene(c: Canvas, w: Int, h: Int) {
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), Color.rgb(16,31,64), Color.rgb(3,8,20), Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bg)
        paint.shader = null
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
        paint.color = Color.rgb(231,185,87)
        paint.textSize = w * .060f
        c.drawText("♫ SongAİ ARENA", w / 2f, h * .13f, paint)
        paint.color = Color.rgb(56,199,244)
        paint.textSize = w * .026f
        c.drawText(ArenaStreamState.category.uppercase(), w / 2f, h * .22f, paint)
        paint.color = Color.WHITE
        paint.textSize = w * .045f
        paint.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        drawLines(c, ArenaStreamState.question, w / 2f, h * .37f, w * .82f, paint, h * .065f)
        paint.color = Color.rgb(231,185,87)
        paint.textSize = w * .12f
        paint.typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
        c.drawText(if (ArenaStreamState.reveal) "CEVAP" else ArenaStreamState.seconds.toString(), w / 2f, h * .70f, paint)
        if (ArenaStreamState.reveal) {
            paint.color = Color.WHITE
            paint.textSize = w * .045f
            c.drawText(ArenaStreamState.answer, w / 2f, h * .78f, paint)
            paint.color = Color.rgb(231,185,87)
            paint.textSize = w * .040f
            c.drawText("KAZANAN: " + ArenaStreamState.winner, w / 2f, h * .87f, paint)
        } else {
            paint.color = Color.rgb(56,199,244)
            paint.textSize = w * .027f
            c.drawText(ArenaStreamState.announcement, w / 2f, h * .87f, paint)
        }
        paint.color = Color.LTGRAY
        paint.textSize = w * .018f
        c.drawText("SONGAI ARENA • CANLI YARIŞMA", w / 2f, h * .96f, paint)
    }

    private fun drawLines(c: Canvas, text: String, cx: Float, start: Float, maxWidth: Float, p: Paint, lineHeight: Float) {
        var line = ""
        var y = start
        for (word in text.split(" ")) {
            val candidate = if (line.isEmpty()) word else "$line $word"
            if (p.measureText(candidate) > maxWidth && line.isNotEmpty()) {
                c.drawText(line, cx, y, p)
                line = word
                y += lineHeight
            } else line = candidate
        }
        if (line.isNotEmpty()) c.drawText(line, cx, y, p)
    }

    override fun stop() {
        running = false
        job?.cancel()
        job = null
        try { surface?.release() } catch (_: Exception) {}
        surface = null
    }

    override fun release() {
        stop()
        renderScope.cancel()
    }

    override fun isRunning() = running
}

class KickStreamService : Service(), ConnectChecker {
    companion object {
        const val ACTION_START = "com.songai.arena.KICK_START"
        const val ACTION_STOP = "com.songai.arena.KICK_STOP"
        const val ACTION_STATE = "com.songai.arena.KICK_STREAM_STATE"
        const val EXTRA_ENDPOINT = "endpoint"
        const val EXTRA_MESSAGE = "message"
        private const val PREFS = "songai_kick_stream"
        private const val PREF_ENDPOINT = "saved_endpoint"

        fun start(context: android.content.Context, endpoint: String) {
            val intent = Intent(context, KickStreamService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_ENDPOINT, endpoint)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
            else context.startService(intent)
        }

        fun stop(context: android.content.Context) {
            context.startService(Intent(context, KickStreamService::class.java).setAction(ACTION_STOP))
        }
    }

    private var encoder: GenericStream? = null
    private var streamWakeLock: PowerManager.WakeLock? = null
    private var activeEndpoint: String? = null

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel("songai_kick", "SongAİ Kick Yayını", NotificationManager.IMPORTANCE_LOW))
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove(PREF_ENDPOINT).apply()
            stopStreamAndRelease()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val endpoint = when (intent?.action) {
            ACTION_START -> intent.getStringExtra(EXTRA_ENDPOINT).orEmpty()
            else -> getSharedPreferences(PREFS, MODE_PRIVATE).getString(PREF_ENDPOINT, "").orEmpty()
        }

        if (endpoint.isBlank()) {
            publish("Kick yayını yeniden başlatılamadı: kayıtlı yayın adresi bulunamadı.")
            stopSelf()
            return START_NOT_STICKY
        }

        startForeground(
            6201,
            NotificationCompat.Builder(this, "songai_kick")
                .setSmallIcon(android.R.drawable.presence_video_online)
                .setContentTitle("SongAİ Arena • Kick")
                .setContentText("Bağımsız yarışma sahnesi canlı yayında")
                .setOngoing(true)
                .build()
        )

        if (encoder?.isStreaming == true && activeEndpoint == endpoint) return START_STICKY

        try {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(PREF_ENDPOINT, endpoint).apply()
            stopEncoderOnly()
            val powerManager = getSystemService(POWER_SERVICE) as PowerManager
            if (streamWakeLock?.isHeld != true) {
                streamWakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SongAIArena:KickStream").apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }

            val stream = GenericStream(this, this, ArenaCanvasSource(), NoAudioSource())
            if (!stream.prepareVideo(1280, 720, 1800000, 25, 2, 0)) {
                throw IllegalStateException("Video kodlayıcı hazırlanamadı.")
            }
            if (!stream.prepareAudio(44100, true, 64000)) {
                throw IllegalStateException("Sessiz ses kanalı hazırlanamadı.")
            }
            encoder = stream
            activeEndpoint = endpoint
            stream.startStream(endpoint)
            publish("Kick yayın kaynağı başlatıldı; yarışma sahnesi uygulamadan bağımsız çalışıyor.")
        } catch (error: Exception) {
            publish("Kick yayını başlatılamadı: " + (error.message ?: "bilinmeyen hata"))
            stopStreamAndRelease()
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun stopEncoderOnly() {
        val old = encoder
        encoder = null
        activeEndpoint = null
        if (old != null) {
            try { if (old.isStreaming) old.stopStream() } catch (error: Exception) {
                android.util.Log.e("SongAI-Kick", "Stream stop failed", error)
            }
            try { old.release() } catch (error: Exception) {
                android.util.Log.e("SongAI-Kick", "Stream release failed", error)
            }
        }
    }

    private fun stopStreamAndRelease() {
        stopEncoderOnly()
        try {
            if (streamWakeLock?.isHeld == true) streamWakeLock?.release()
        } catch (_: Exception) {}
        streamWakeLock = null
    }

    private fun publish(message: String) {
        sendBroadcast(Intent(ACTION_STATE).setPackage(packageName).putExtra(EXTRA_MESSAGE, message))
    }

    override fun onConnectionStarted(url: String) { publish("Kick RTMPS bağlantısı kuruluyor…") }
    override fun onConnectionSuccess() { publish("Kick yayını başladı. Uygulamadan çıkabilirsin; yarışma sahnesi yayında kalır.") }
    override fun onNewBitrate(bitrate: Long) {}
    override fun onConnectionFailed(reason: String) {
        publish("Kick yayın hatası: $reason")
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove(PREF_ENDPOINT).apply()
        stopStreamAndRelease()
        stopSelf()
    }
    override fun onDisconnect() { publish("Kick yayını durdu.") }
    override fun onAuthError() {
        publish("Kick yayın anahtarı reddedildi.")
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove(PREF_ENDPOINT).apply()
        stopStreamAndRelease()
        stopSelf()
    }
    override fun onAuthSuccess() { publish("Kick yayın anahtarı doğrulandı.") }
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopStreamAndRelease()
        publish("Kick yayın servisi kapatıldı.")
        super.onDestroy()
    }
}