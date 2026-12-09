package nl.spraakie.ui.components

import java.util.Locale

/** Short file size like Android shows it: decimal units, "190 MB", "1,3 GB" (locale decimal sign). */
fun formatBytes(bytes: Long, locale: Locale = Locale.getDefault()): String {
    if (bytes < 1000) return "$bytes B"
    val units = listOf("kB", "MB", "GB", "TB")
    var value = bytes / 1000.0
    var unit = 0
    while (value >= 1000 && unit < units.lastIndex) {
        value /= 1000
        unit++
    }
    val pattern = if (value < 10) "%.1f" else "%.0f"
    return String.format(locale, pattern, value) + " " + units[unit]
}
