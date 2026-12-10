package nl.spraakie.desktop

import nl.spraakie.engine.CrashReport
import nl.spraakie.engine.NativeRuntime
import nl.spraakie.engine.PreviousExit
import nl.spraakie.platform.DesktopPlatform
import nl.spraakie.platform.Platform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Test
import java.io.File
import java.nio.file.Files

class CrashReportTest {
    private val dir = Files.createTempDirectory("crash").toFile()
    private val desktop = DesktopPlatform(nativeLibraryDir = System.getProperty("spraakie.nativeDir"), dataDirOverride = dir)

    private fun platform(exit: PreviousExit?, asked: MutableList<Long> = mutableListOf()): Platform =
        object : Platform by desktop {
            override fun previousExit(afterMillis: Long): PreviousExit? {
                asked += afterMillis
                return exit?.takeIf { it.timestamp > afterMillis }
            }
        }

    @Test
    fun keepsAReportAfterACrashWithTheLastMessages() {
        val report = CrashReport(dir)
        report.nativeLog.writeText("I whisper: transcribing 12.0 s on the GPU\nE ggml abort: ggml-opencl.cpp:123: GGML_ASSERT(x) failed\n")
        report.collect(platform(PreviousExit(1000, true, "Reden: crash (native code) (5), status 6")))
        val text = report.text
        assertNotNull(text)

        assertTrue(text!!.contains("crash (native code)"))
        assertTrue(text.contains("GGML_ASSERT"))

        // The same stop is reported only once; dismissing removes it.
        report.dismiss()
        val asked = mutableListOf<Long>()
        report.collect(platform(PreviousExit(1000, true, "again"), asked))
        assertEquals(listOf(1000L), asked)
        assertNull(report.text)
    }

    @Test
    fun theEnginesWriteTheirMessagesToTheLog() {
        // Only when this test loads the native code first (run on its own).
        assumeFalse(System.getenv("SPRAAKIE_LOG_TEST") == null)
        val report = CrashReport(dir)
        NativeRuntime.logFile = report.nativeLog
        NativeRuntime.ensureLoaded(desktop)
        val log = report.nativeLog.readText()
        println(log.lines().take(5).joinToString("\n"))
        assertTrue(log.contains("Spraakie native start"))
    }

    @Test
    fun noReportAfterANormalStop() {
        val report = CrashReport(dir)
        report.collect(platform(PreviousExit(2000, false, "Reden: door de gebruiker gestopt")))
        assertNull(report.text)
        report.collect(platform(null))
        assertNull(report.text)
    }

    @Test
    fun reportsAStopDuringGpuWork() {
        // Stopped by the system while the GPU was busy for the first time: worth knowing why.
        File(dir, "gpu-busy").createNewFile()
        val report = CrashReport(dir)
        report.collect(platform(PreviousExit(3000, false, "Reden: te weinig geheugen (3)")))
        assertTrue(report.text!!.contains("Bezig met: GPU"))
        assertTrue(report.text!!.contains("te weinig geheugen"))
    }
}
