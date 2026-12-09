package nl.spraakie.engine

import nl.spraakie.platform.Platform

/**
 * Loads the native inference runtime (llama.cpp + whisper.cpp on a shared ggml).
 * Everything in here runs on the device's own CPU; nothing is sent anywhere.
 */
object NativeRuntime {
    @Volatile
    private var loaded = false

    fun ensureLoaded(platform: Platform) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            platform.loadNativeLibrary("spraakie")
            nativeInit(platform.nativeLibraryDir)
            loaded = true
        }
    }

    fun llamaVersion(): String = nativeLlamaVersion()
    fun whisperVersion(): String = nativeWhisperVersion()
    fun systemInfo(): String = nativeSystemInfo()

    private external fun nativeInit(nativeLibDir: String)
    private external fun nativeSystemInfo(): String
    private external fun nativeLlamaVersion(): String
    private external fun nativeWhisperVersion(): String
}
