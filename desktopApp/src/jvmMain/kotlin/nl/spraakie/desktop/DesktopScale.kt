package nl.spraakie.desktop

import java.awt.GraphicsEnvironment
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Screen scaling for the desktop window.
 *
 * Windows and macOS tell Java about HiDPI screens, so the window is already scaled there. On Linux
 * Java often does not know: on KDE Plasma (Wayland and X11) and with fractional scaling the app then
 * comes out far too small. This reads the desktop's own scale setting and returns how much extra
 * scaling the app should apply itself.
 */
object DesktopScale {
    /** Extra factor on top of what Java already applies (1 when nothing needs to change). */
    fun extraFactor(): Float {
        val wanted = if (System.getProperty("os.name").lowercase().startsWith("linux")) {
            detectLinux(System.getenv(), File(System.getProperty("user.home")), ::run)
        } else {
            System.getenv("SPRAAKIE_SCALE")?.toFloatOrNull()
        } ?: return 1f
        return extraFactor(wanted, javaScale())
    }

    internal fun extraFactor(wanted: Float, javaScale: Float): Float {
        val extra = wanted / javaScale.coerceAtLeast(0.5f)
        return if (extra > 1.05f || extra < 0.95f) extra.coerceIn(0.5f, 4f) else 1f
    }

    /** The scale Java's AWT already uses for the main screen (1 on most Linux desktops). */
    private fun javaScale(): Float = runCatching {
        if (GraphicsEnvironment.isHeadless()) return 1f
        GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration
            .defaultTransform.scaleX.toFloat()
    }.getOrDefault(1f)

    /**
     * The scale the Linux desktop uses, or null when it cannot be found (then nothing changes).
     * Order: own override, GTK, Qt, KDE Plasma settings, X11 Xft.dpi (set by KDE and GNOME).
     */
    internal fun detectLinux(env: Map<String, String>, home: File, run: (List<String>) -> String?): Float? {
        env["SPRAAKIE_SCALE"]?.toFloatOrNull()?.let { return it }

        val gdk = env["GDK_SCALE"]?.toFloatOrNull()
        if (gdk != null && gdk > 1f) return gdk * (env["GDK_DPI_SCALE"]?.toFloatOrNull() ?: 1f)
        env["QT_SCALE_FACTOR"]?.toFloatOrNull()?.takeIf { it > 1f }?.let { return it }

        // KDE Plasma: Wayland scale for X11 apps, then the X11 global scale.
        val config = env["XDG_CONFIG_HOME"]?.let(::File) ?: File(home, ".config")
        iniValue(File(config, "kwinrc"), "Xwayland", "Scale")?.toFloatOrNull()?.takeIf { it > 1f }?.let { return it }
        iniValue(File(config, "kdeglobals"), "KScreen", "ScaleFactor")?.toFloatOrNull()?.takeIf { it > 1f }?.let { return it }

        // X resources: Xft.dpi = 96 × scale (KDE and GNOME keep it up to date).
        run(listOf("xrdb", "-query"))?.let(::xftDpi)?.let { dpi -> if (dpi > 100f) return dpi / 96f }

        // GNOME integer scaling (0 = automatic).
        run(listOf("gsettings", "get", "org.gnome.desktop.interface", "scaling-factor"))
            ?.trim()?.substringAfterLast(' ')?.toFloatOrNull()?.takeIf { it > 1f }?.let { return it }
        return null
    }

    internal fun xftDpi(xrdb: String): Float? =
        xrdb.lineSequence().map { it.trim() }.firstOrNull { it.startsWith("Xft.dpi:") }
            ?.substringAfter(':')?.trim()?.toFloatOrNull()

    /** Reads key=value from [group] in a KDE-style ini file. */
    internal fun iniValue(file: File, group: String, key: String): String? {
        if (!file.isFile) return null
        var inGroup = false
        for (line in file.readLines()) {
            val t = line.trim()
            if (t.startsWith("[")) inGroup = t == "[$group]"
            else if (inGroup && t.substringBefore('=').trim() == key) return t.substringAfter('=').trim()
        }
        return null
    }

    private fun run(command: List<String>): String? = runCatching {
        // Output is small; wait first so a hanging command cannot block startup.
        val p = ProcessBuilder(command).redirectErrorStream(true).start()
        if (!p.waitFor(2, TimeUnit.SECONDS)) { p.destroyForcibly(); return@runCatching null }
        if (p.exitValue() == 0) p.inputStream.bufferedReader().readText() else null
    }.getOrNull()
}
