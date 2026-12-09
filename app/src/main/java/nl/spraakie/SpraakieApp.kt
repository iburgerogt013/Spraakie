package nl.spraakie

import android.app.Application
import android.content.ComponentCallbacks2
import kotlinx.coroutines.launch
import nl.spraakie.platform.AndroidPlatform

class SpraakieApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(AndroidPlatform(this))
        container.scope.launch { container.notes.load() }
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Give memory back when the app is in the background and the system needs it.
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            container.scope.launch {
                container.llama.release()
                container.whisper.release()
            }
        }
    }
}
