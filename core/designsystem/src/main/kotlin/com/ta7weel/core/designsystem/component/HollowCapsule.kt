package com.ta7weel.core.designsystem.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import com.ta7weel.core.designsystem.theme.Ta7weelTheme

/**
 * The capsule with nothing in it, for screens with nothing to show.
 * When [broken], the halves have come apart and the source half is red.
 */
@Composable
internal fun HollowCapsule(broken: Boolean, modifier: Modifier = Modifier) {
    val source = if (broken) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary
    val target = if (broken) MaterialTheme.colorScheme.outline else Ta7weelTheme.formatColors.target
    Canvas(modifier.size(width = 148.dp, height = 56.dp)) {
        val line = 3.dp.toPx()
        val gap = if (broken) 14.dp.toPx() else 5.dp.toPx()
        val area = Size(size.width - line, size.height - line)
        val seam = area.width * 0.44f
        val stroke = Stroke(line, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val waiting = Stroke(
            line,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(line * 2, line * 2.4f))
        )
        drawInReadingDirection {
            translate(line / 2, line / 2) {
                drawPath(sourceHalf(seam, area), source, style = stroke)
                drawPath(targetHalf(seam + gap, area), target, style = waiting)
            }
        }
    }
}

private fun sourceHalf(end: Float, size: Size) = Path().apply {
    moveTo(end, 0f)
    lineTo(end + size.height * CHEVRON_DEPTH, size.height / 2)
    lineTo(end, size.height)
    lineTo(size.height / 2, size.height)
    arcTo(Rect(0f, 0f, size.height, size.height), 90f, 180f, forceMoveTo = false)
    close()
}

private fun targetHalf(start: Float, size: Size) = Path().apply {
    moveTo(start, 0f)
    lineTo(size.width - size.height / 2, 0f)
    arcTo(Rect(size.width - size.height, 0f, size.width, size.height), 270f, 180f, forceMoveTo = false)
    lineTo(start, size.height)
    lineTo(start + size.height * CHEVRON_DEPTH, size.height / 2)
    close()
}
