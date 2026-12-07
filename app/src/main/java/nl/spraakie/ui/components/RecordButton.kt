package nl.spraakie.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The big round record button. Rings breathe with the microphone level while recording. */
@Composable
fun RecordButton(
    recording: Boolean,
    level: Float,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 132.dp,
) {
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val error = MaterialTheme.colorScheme.error
    val levelAnim by animateFloatAsState(level, spring(stiffness = 300f), label = "level")
    val idle = rememberInfiniteTransition(label = "idle")
    val breathe by idle.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(tween(1800), RepeatMode.Reverse),
        label = "breathe",
    )
    val pressScale by animateFloatAsState(if (recording) 0.92f else 1f, label = "press")

    Box(modifier.size(size * 1.8f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val base = size.toPx() / 2
            if (recording) {
                drawCircle(error.copy(alpha = 0.10f), radius = base * (1.18f + levelAnim * 0.55f))
                drawCircle(error.copy(alpha = 0.16f), radius = base * (1.08f + levelAnim * 0.30f))
            } else if (enabled) {
                drawCircle(primary.copy(alpha = 0.08f), radius = base * 1.32f * breathe)
                drawCircle(primary.copy(alpha = 0.12f), radius = base * 1.14f * breathe)
            }
        }
        val brush = when {
            !enabled -> Brush.linearGradient(listOf(Color.Gray, Color.DarkGray))
            recording -> Brush.linearGradient(listOf(error, error.copy(alpha = 0.8f)))
            else -> Brush.linearGradient(listOf(primary, tertiary))
        }
        Box(
            Modifier
                .size(size)
                .scale(pressScale)
                .clip(CircleShape)
                .background(brush)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .semantics { contentDescription = if (recording) "Stop opname" else "Start opname" },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (recording) Icons.Rounded.Stop else Icons.Rounded.Mic,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(size * 0.42f),
            )
        }
    }
}

/** Scrolling bar visualisation of recent microphone levels. */
@Composable
fun Waveform(levels: List<Float>, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary) {
    Canvas(
        modifier
            .fillMaxWidth()
            .height(56.dp),
    ) {
        if (levels.isEmpty()) return@Canvas
        val barWidth = 4.dp.toPx()
        val gap = 3.dp.toPx()
        val count = ((size.width + gap) / (barWidth + gap)).toInt().coerceAtLeast(1)
        val visible = levels.takeLast(count)
        val startX = size.width - visible.size * (barWidth + gap) + gap
        visible.forEachIndexed { i, l ->
            val h = (size.height * (0.08f + 0.92f * l.coerceIn(0f, 1f)))
            val x = startX + i * (barWidth + gap)
            val alpha = 0.35f + 0.65f * (i + 1f) / visible.size
            drawRoundRect(
                color = color.copy(alpha = alpha),
                topLeft = Offset(x, (size.height - h) / 2),
                size = Size(barWidth, h),
                cornerRadius = CornerRadius(barWidth / 2),
            )
        }
    }
}
