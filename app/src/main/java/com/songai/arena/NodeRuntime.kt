package com.songai.arena

import android.content.Context
import android.content.res.AssetManager
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * One Node.js instance per Android app process. The token is shared across
 * Activity recreation so a newly-created client can reuse the same local
 * bridge instead of attempting to start a second Node instance.
 */
object NodeRuntime {
    val bridgeToken: String = UUID.randomUUID().toString()
    @Volatile var bridgePort: Int = 38177
        private set
    private val started = AtomicBoolean(false)
    private val startLock = Any()
    private val librariesLoaded = AtomicBoolean(false)
    @Volatile private var failure: String? = null

    @JvmStatic
    external fun start(
        arguments: Array<String>,
        home: String,
        temp: String,
        workingDirectory: String
    ): Int

    fun failureMessage(): String? = failure

    fun ensureStarted(context: Context) {
        synchronized(startLock) {
        if (!started.compareAndSet(false, true)) {
            failure?.let { throw IllegalStateException(it) }
            return
        }
        val appContext = context.applicationContext
        try {
            val nodeDir = File(appContext.filesDir, "nodejs-project")
            val lastUpdateTime = appContext.packageManager.getPackageInfo(appContext.packageName, 0).lastUpdateTime
            val runtimePrefs = appContext.getSharedPreferences("songai_node_runtime", Context.MODE_PRIVATE)
            if (runtimePrefs.getLong("assets_last_update_time", 0L) != lastUpdateTime || !File(nodeDir, "main.mjs").exists()) {
                if (nodeDir.exists()) nodeDir.deleteRecursively()
                copyAssetFolder(appContext.assets, "nodejs-project", nodeDir)
                runtimePrefs.edit().putLong("assets_last_update_time", lastUpdateTime).apply()
            }
            bridgePort = 38177 + ((appContext.packageName.hashCode() and 0x7fffffff) % 20000)
            loadNativeLibraries()
            val cache = appContext.cacheDir
            val args = arrayOf("node", File(nodeDir, "main.mjs").absolutePath, bridgeToken, bridgePort.toString())
            thread(name = "songai-node-runtime") {
                try {
                    val exitCode = start(args, appContext.filesDir.absolutePath, cache.absolutePath, nodeDir.absolutePath)
                    failure = "Yerleşik LIVE motoru durdu (kod: $exitCode). Uygulamayı yeniden başlatın."
                } catch (error: Throwable) {
                    failure = "Yerleşik LIVE motoru başlatılamadı: ${error.message}. Uygulamayı yeniden başlatın."
                }
            }
        } catch (error: Throwable) {
            val message = "Yerleşik LIVE motoru hazırlanamadı: ${error.message}"
            failure = message
            throw error
        }
        }
    }

    private fun loadNativeLibraries() {
        if (librariesLoaded.compareAndSet(false, true)) {
            try {
                System.loadLibrary("node")
                System.loadLibrary("songai-node")
            } catch (error: Throwable) {
                librariesLoaded.set(false)
                throw error
            }
        }
    }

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
}
