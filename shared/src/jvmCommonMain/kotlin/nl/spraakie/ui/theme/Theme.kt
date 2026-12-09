package nl.spraakie.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val LightColors = lightColorScheme(
    primary = Violet40,
    onPrimary = Color.White,
    primaryContainer = Violet90,
    onPrimaryContainer = Violet10,
    secondary = Violet30,
    secondaryContainer = Violet95,
    onSecondaryContainer = Violet20,
    tertiary = Emerald40,
    onTertiary = Color.White,
    tertiaryContainer = Emerald90,
    onTertiaryContainer = Emerald20,
    error = Coral40,
    background = Ink98,
    onBackground = Ink10,
    surface = Ink98,
    onSurface = Ink10,
    surfaceVariant = Ink95,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF8F5FD),
    surfaceContainer = Ink95,
    surfaceContainerHigh = Color(0xFFEEEAF6),
    surfaceContainerHighest = Ink90,
)

private val DarkColors = darkColorScheme(
    primary = Violet80,
    onPrimary = Violet20,
    primaryContainer = Violet30,
    onPrimaryContainer = Violet90,
    secondary = Violet80,
    secondaryContainer = Ink30,
    onSecondaryContainer = Violet90,
    tertiary = Emerald80,
    onTertiary = Emerald20,
    tertiaryContainer = Emerald30,
    onTertiaryContainer = Emerald90,
    error = Coral80,
    background = Ink10,
    onBackground = Ink90,
    surface = Ink10,
    onSurface = Ink90,
    surfaceVariant = Ink25,
    surfaceContainerLowest = Color(0xFF0D0D12),
    surfaceContainerLow = Ink20,
    surfaceContainer = Ink20,
    surfaceContainerHigh = Ink25,
    surfaceContainerHighest = Ink30,
)

/** Extra colours used for the "runs locally" signal, consistent in light and dark mode. */
@Immutable
data class LocalColors(val local: Color, val onLocal: Color, val localContainer: Color, val onLocalContainer: Color)

val LocalSpraakieColors = staticCompositionLocalOf {
    LocalColors(Emerald40, Color.White, Emerald90, Emerald20)
}

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

@Composable
fun SpraakieTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors: ColorScheme = if (darkTheme) DarkColors else LightColors
    val local = if (darkTheme) {
        LocalColors(Emerald80, Emerald20, Emerald30, Emerald90)
    } else {
        LocalColors(Emerald40, Color.White, Emerald90, Emerald20)
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalSpraakieColors provides local) {
        MaterialTheme(colorScheme = colors, typography = AppTypography, shapes = AppShapes, content = content)
    }
}
