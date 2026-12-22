package com.songai.arena

/**
 * JNI entry point for the Node.js runtime embedded in this APK.
 * The caller must invoke start() on a background thread; node::Start blocks
 * until the embedded event loop exits.
 */
object NodeRuntime {
    init {
        System.loadLibrary("node")
        System.loadLibrary("songai-node")
    }

    @JvmStatic
    external fun start(
        arguments: Array<String>,
        home: String,
        temp: String,
        workingDirectory: String
    ): Int
}
