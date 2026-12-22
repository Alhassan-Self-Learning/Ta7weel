package com.ta7weel.core.designsystem.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.ta7weel.core.designsystem.R
import com.ta7weel.core.designsystem.theme.Ta7weelTheme
import kotlin.math.roundToInt

enum class CapsuleSize { Small, Large }

/**
 * The mark of Ta7weel: what a file is, pointing at what it becomes.
 *
 * The seam between the two halves is the arrow, and it follows the reading direction. When [done] turns
 * true, the source slides into the target. Android's "remove animations" setting skips the movement.
 */
@Composable
fun FormatCapsule(
    source: String,
    target: String,
    modifier: Modifier = Modifier,
    done: Boolean = false,
    size: CapsuleSize = CapsuleSize.Small
) {
    val colors = Ta7weelTheme.formatColors
    val large = size == CapsuleSize.Large
    val settled by animateFloatAsState(if (done) 1f else 0f, tween(durationMillis = 450), label = "capsule")
    val description = stringResource(if (done) R.string.ds_capsule_done else R.string.ds_capsule, source, target)
    val textStyle = if (large) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.labelMedium
    val edge = if (large) 20.dp else 11.dp
    val verticalPadding = if (large) 8.dp else 3.dp
    val gap = if (large) 4.dp else 2.dp
    // Where the source half ends. Set while measuring, read while drawing.
    val seam = remember { mutableFloatStateOf(0f) }

    Layout(
        modifier = modifier
            .clearAndSetSemantics { contentDescription = description }
            .clip(CircleShape)
            .drawBehind {
                val canvas = this.size
                val sourceEnd = seam.floatValue
                drawInReadingDirection {
                    val open = sourceEnd > gap.toPx()
                    val targetStart = if (open) sourceEnd + gap.toPx() else 0f
                    drawPath(
                        chevronPath(targetStart, canvas.width, canvas, notched = open, pointed = false),
                        lerp(colors.targetContainer, colors.target, settled)
                    )
                    if (open) {
                        drawPath(
                            chevronPath(0f, sourceEnd, canvas, notched = false, pointed = true),
                            colors.sourceContainer
                        )
                    }
                }
            },
        content = {
            Text(
                source,
                color = colors.onSourceContainer,
                style = textStyle,
                maxLines = 1,
                modifier = Modifier.graphicsLayer { alpha = 1f - settled }
            )
            Text(
                target,
                color = lerp(colors.onTargetContainer, colors.onTarget, settled),
                style = textStyle,
                maxLines = 1
            )
        }
    ) { measurables, _ ->
        val (sourceText, targetText) = measurables.map { it.measure(Constraints()) }
        val height = maxOf(sourceText.height, targetText.height) + verticalPadding.roundToPx() * 2
        val point = height * CHEVRON_DEPTH
        val near = (edge / 2).toPx()
        val sourceWidth = (edge.toPx() + sourceText.width + near / 2) * (1f - settled)
        val targetLead = (gap.toPx() + point + near) * (1f - settled) + edge.toPx() * settled
        val width = (sourceWidth + targetLead + targetText.width + edge.toPx()).roundToInt()
        seam.floatValue = sourceWidth

        layout(width, height) {
            val slide = settled * sourceText.width / 2
            sourceText.placeRelative((edge.toPx() + slide).roundToInt(), (height - sourceText.height) / 2)
            targetText.placeRelative((sourceWidth + targetLead).roundToInt(), (height - targetText.height) / 2)
        }
    }
}
