package com.ta7weel.core.designsystem.component

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.LayoutDirection

/** How far the point of the arrow reaches, as a share of the height. */
internal const val CHEVRON_DEPTH = 0.3f

/**
 * A block whose end is an arrow point at [end]. With [notched] its start is cut to receive such a point.
 * Always drawn for left to right. [drawInReadingDirection] turns it around for Arabic.
 */
internal fun chevronPath(
    start: Float,
    end: Float,
    size: Size,
    notched: Boolean,
    pointed: Boolean,
    depth: Float = size.height * CHEVRON_DEPTH
) = Path().apply {
    moveTo(start, 0f)
    lineTo(end, 0f)
    if (pointed) lineTo(end + depth, size.height / 2)
    lineTo(end, size.height)
    lineTo(start, size.height)
    if (notched) lineTo(start + depth, size.height / 2)
    close()
}

internal fun DrawScope.drawInReadingDirection(block: DrawScope.() -> Unit) {
    if (layoutDirection == LayoutDirection.Rtl) scale(scaleX = -1f, scaleY = 1f, block = block) else block()
}
