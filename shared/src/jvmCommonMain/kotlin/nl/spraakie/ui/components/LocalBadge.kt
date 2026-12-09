package nl.spraakie.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import nl.spraakie.BuildInfo
import nl.spraakie.ui.theme.LocalSpraakieColors

/** Always-visible pill that says everything runs on this device. Tap for details. */
@Composable
fun LocalBadge(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalSpraakieColors.current
    val words = LocalDeviceWords.current
    val pulse = rememberInfiniteTransition(label = "pulse")
    val alpha by pulse.animateFloat(
        initialValue = 1f,
        targetValue = 0.35f,
        animationSpec = infiniteRepeatable(tween(1400), RepeatMode.Reverse),
        label = "dot",
    )
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = colors.localContainer,
        contentColor = colors.onLocalContainer,
        modifier = modifier.semantics { contentDescription = "Alles draait lokaal op ${words.thisOne}. ${words.tap.capitalized()} voor details." },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(start = 8.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        ) {
            Icon(Icons.Rounded.Shield, contentDescription = null, modifier = Modifier.size(16.dp))
            Text("100% lokaal", style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
            Box(
                Modifier
                    .size(6.dp)
                    .alpha(alpha)
                    .background(colors.local, CircleShape),
            )
        }
    }
}

/** Small chip showing the app version. */
@Composable
fun VersionChip(modifier: Modifier = Modifier) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    ) {
        Text(
            "v${BuildInfo.VERSION_NAME}",
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}
