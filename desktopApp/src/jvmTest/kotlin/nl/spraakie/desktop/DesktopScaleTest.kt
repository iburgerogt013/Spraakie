package nl.spraakie.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.nio.file.Files

class DesktopScaleTest {
    private val home: File = Files.createTempDirectory("home").toFile()
    private fun noCommands(@Suppress("UNUSED_PARAMETER") c: List<String>): String? = null

    @Test
    fun ownOverrideWins() {
        assertEquals(1.75f, DesktopScale.detectLinux(mapOf("SPRAAKIE_SCALE" to "1.75", "GDK_SCALE" to "2"), home, ::noCommands))
    }

    @Test
    fun gtkAndQtVariables() {
        assertEquals(2f, DesktopScale.detectLinux(mapOf("GDK_SCALE" to "2"), home, ::noCommands))
        assertEquals(1.5f, DesktopScale.detectLinux(mapOf("QT_SCALE_FACTOR" to "1.5"), home, ::noCommands))
    }

    @Test
    fun kdePlasmaWaylandAndX11() {
        val config = File(home, ".config").apply { mkdirs() }
        File(config, "kdeglobals").writeText("[General]\nfoo=bar\n\n[KScreen]\nScaleFactor=1.25\n")
        assertEquals(1.25f, DesktopScale.detectLinux(emptyMap(), home, ::noCommands))
        File(config, "kwinrc").writeText("[Compositing]\nBackend=OpenGL\n\n[Xwayland]\nScale=1.5\n")
        assertEquals(1.5f, DesktopScale.detectLinux(emptyMap(), home, ::noCommands))
    }

    @Test
    fun xftDpiFromXrdb() {
        val xrdb = "Xcursor.size:\t24\nXft.antialias:\t1\nXft.dpi:\t144\n"
        assertEquals(1.5f, DesktopScale.detectLinux(emptyMap(), home) { if (it.first() == "xrdb") xrdb else null })
        // 96 dpi is normal: nothing to do
        assertNull(DesktopScale.detectLinux(emptyMap(), home) { if (it.first() == "xrdb") "Xft.dpi: 96\n" else null })
    }

    @Test
    fun gnomeScalingFactor() {
        assertEquals(2f, DesktopScale.detectLinux(emptyMap(), home) { if (it.first() == "gsettings") "uint32 2\n" else null })
    }

    @Test
    fun extraFactorOnlyWhereJavaDidNotScale() {
        assertEquals(1.5f, DesktopScale.extraFactor(1.5f, 1f), 0.001f)
        assertEquals(1f, DesktopScale.extraFactor(2f, 2f), 0.001f) // Java already scaled
        assertEquals(1f, DesktopScale.extraFactor(1.02f, 1f), 0.001f)
    }

    @Test
    fun zoomSteps() {
        assertEquals(110, nextZoom(100, +1))
        assertEquals(90, nextZoom(100, -1))
        assertEquals(100, nextZoom(175, 0))
        assertEquals(250, nextZoom(250, +1))
        assertEquals(75, nextZoom(75, -1))
    }
}
