package com.ta7weel.feature.convert

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp

/** Moves items of a grid that are held and dragged. The keys of the items have to be numbers. */
@Stable
internal class GridDrag(
    private val grid: LazyGridState,
    /** What the grid leaves free at its left side. Its items are counted from there. */
    private val sidePadding: Float,
    private val onMove: (Int, Int) -> Unit
) {
    /** The key of the item under the finger. */
    var held by mutableStateOf<Int?>(null)
        private set
    private var finger = Offset.Zero

    fun start(at: Offset): Boolean {
        finger = at
        held = itemAt(at)?.key as? Int
        return held != null
    }

    fun dragBy(change: Offset) {
        finger += change
        moveToFinger()
    }

    fun end() {
        held = null
    }

    private fun moveToFinger() {
        val id = held ?: return
        val under = itemAt(finger)?.key as? Int ?: return
        if (under != id) onMove(id, under)
    }

    /** Scrolls for as long as the finger rests near the top or the bottom. */
    suspend fun scrollAtEdges() {
        while (held != null) {
            withFrameNanos {}
            val height = grid.layoutInfo.viewportSize.height
            val edge = height / EDGE
            val speed = when {
                finger.y < edge -> (finger.y - edge) / edge
                finger.y > height - edge -> (finger.y - (height - edge)) / edge
                else -> 0f
            }.coerceIn(-1f, 1f)
            if (speed != 0f && grid.scrollBy(speed * height / FRAMES_PER_SCREEN) != 0f) moveToFinger()
        }
    }

    private fun itemAt(place: Offset): LazyGridItemInfo? {
        val info = grid.layoutInfo
        val x = (place.x - sidePadding).toInt()
        val y = (place.y + info.viewportStartOffset).toInt()
        return info.visibleItemsInfo.find {
            x in it.offset.x until it.offset.x + it.size.width && y in it.offset.y until it.offset.y + it.size.height
        }
    }

    private companion object {
        const val EDGE = 6
        const val FRAMES_PER_SCREEN = 40
    }
}

@Composable
internal fun rememberGridDrag(grid: LazyGridState, sidePadding: Dp, onMove: (Int, Int) -> Unit): GridDrag {
    val move by rememberUpdatedState(onMove)
    val padding = with(LocalDensity.current) { sidePadding.toPx() }
    val drag = remember(grid, padding) { GridDrag(grid, padding) { id, place -> move(id, place) } }
    LaunchedEffect(drag, drag.held != null) { drag.scrollAtEdges() }
    return drag
}

/** Holding an item picks it up. A tap and an ordinary scroll stay what they are. */
@Composable
internal fun Modifier.draggableItems(drag: GridDrag): Modifier {
    val haptics = LocalHapticFeedback.current
    return pointerInput(drag) {
        detectDragGesturesAfterLongPress(
            onDragStart = { if (drag.start(it)) haptics.performHapticFeedback(HapticFeedbackType.LongPress) },
            onDrag = { change, amount ->
                change.consume()
                drag.dragBy(amount)
            },
            onDragEnd = drag::end,
            onDragCancel = drag::end
        )
    }
}
