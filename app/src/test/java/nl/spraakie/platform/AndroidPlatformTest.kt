package nl.spraakie.platform

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AndroidPlatformTest {
    private val platform = AndroidPlatform(ApplicationProvider.getApplicationContext())

    @Test
    fun preparesTheNpuProgramsWhenTheBuildHasThem() {
        // The Snapdragon NPU loads its programs from this folder; without it no session opens.
        val bundled = runCatching {
            ApplicationProvider.getApplicationContext<android.content.Context>().assets.list("htp")
        }.getOrNull().orEmpty().filter { it.endsWith(".so") }
        val dir = platform.npuProgramDir()
        if (bundled.isEmpty()) return
        val files = File(dir!!).list().orEmpty().filter { it.endsWith(".so") }.sorted()
        assertEquals(bundled.sorted(), files)
        assertTrue(files.any { it.startsWith("libggml-htp-v") })
    }

    @Test
    fun theAndroidPlatformProvidesTheNpuFolder() {
        // A regression guard: this override went missing once, and the NPU stopped working.
        assertEquals(AndroidPlatform::class.java, AndroidPlatform::class.java.getMethod("npuProgramDir").declaringClass)
    }
}
