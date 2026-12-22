package com.ta7weel.core.designsystem.component

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection

/**
 * A file name on one line. The middle is cut when it is too long, so the ending stays visible.
 *
 * The name keeps its own direction, so `report (1).pdf` stays readable in Arabic. It still lines up
 * with the rest of the screen, which plain "start" alignment would not do.
 */
@Composable
fun FileNameText(name: String, style: TextStyle, modifier: Modifier = Modifier) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Text(
        text = isolateLatinEnding(name),
        modifier = modifier,
        style = style.copy(textDirection = TextDirection.Content),
        textAlign = if (rtl) TextAlign.Right else TextAlign.Left,
        maxLines = 1,
        overflow = TextOverflow.MiddleEllipsis
    )
}

/**
 * Keeps the end of an Arabic name together. Without this, the 4 in `المحاضرة 4.mkv` moves to the other
 * side of `mkv`, because digits after Arabic letters follow Arabic order.
 */
internal fun isolateLatinEnding(name: String): String {
    val lastRtl = name.indexOfLast {
        val direction = Character.getDirectionality(it)
        direction == Character.DIRECTIONALITY_RIGHT_TO_LEFT ||
            direction == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC
    }
    if (lastRtl == -1) return name
    val start = (lastRtl + 1..name.lastIndex).firstOrNull { name[it].isLetterOrDigit() } ?: return name
    return name.substring(0, start) + LEFT_TO_RIGHT_ISOLATE + name.substring(start) + POP_ISOLATE
}

private const val LEFT_TO_RIGHT_ISOLATE = '\u2066'
private const val POP_ISOLATE = '\u2069'
