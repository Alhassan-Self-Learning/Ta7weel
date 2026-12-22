package com.ta7weel.core.designsystem.component

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.ta7weel.core.designsystem.theme.Ta7weelTheme

/**
 * Copper turning green. The front edge is the same arrow as in [FormatCapsule].
 *
 * Pass null when the real percentage is unknown: the bar then moves without claiming any progress.
 * It says nothing to TalkBack, so the row around it must describe the progress.
 */
@Composable
fun ConversionProgress(percent: Int?, modifier: Modifier = Modifier) {
    val colors = Ta7weelTheme.formatColors
    val shape = modifier.fillMaxWidth().height(10.dp).clip(CircleShape)
    if (percent == null) {
        val sweep by rememberInfiniteTransition(label = "progress").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(durationMillis = 1600, easing = LinearEasing)),
            label = "sweep"
        )
        Canvas(shape) {
            drawRect(colors.sourceContainer)
            val length = size.width * 0.3f
            val start = (size.width + length) * sweep - length
            drawInReadingDirection {
                drawPath(chevronPath(start, start + length, size, notched = true, pointed = true), colors.target)
            }
        }
    } else {
        Canvas(shape) {
            drawRect(colors.sourceContainer)
            val end = size.width * percent.coerceIn(0, 100) / 100f
            if (end > 0f) {
                drawInReadingDirection {
                    drawPath(chevronPath(0f, end, size, notched = false, pointed = true), colors.target)
                }
            }
        }
    }
}
