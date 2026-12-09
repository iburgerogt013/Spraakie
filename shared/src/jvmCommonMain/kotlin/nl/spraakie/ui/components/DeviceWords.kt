package nl.spraakie.ui.components

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * How the app refers to the device it runs on: "je toestel"/"telefoon" on Android,
 * "je computer" on Windows, Linux and macOS. The desktop app provides [COMPUTER].
 */
data class DeviceWords(
    /** "je toestel" / "je computer" */
    val yours: String,
    /** "dit toestel" / "deze computer" */
    val thisOne: String,
    /** "telefoon" / "computer" (for battery/processor sentences) */
    val kind: String,
    /** "tik" / "klik" */
    val tap: String,
) {
    companion object {
        val PHONE = DeviceWords(yours = "je toestel", thisOne = "dit toestel", kind = "telefoon", tap = "tik")
        val COMPUTER = DeviceWords(yours = "je computer", thisOne = "deze computer", kind = "computer", tap = "klik")
    }
}

val LocalDeviceWords = staticCompositionLocalOf { DeviceWords.PHONE }

fun String.capitalized(): String = replaceFirstChar { it.uppercase() }
