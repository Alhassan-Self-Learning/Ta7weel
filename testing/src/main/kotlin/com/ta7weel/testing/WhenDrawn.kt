package com.ta7weel.testing

import android.os.Looper
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import java.time.Duration
import org.robolectric.Shadows.shadowOf

private const val TRIES = 20
private const val FRAME_MILLIS = 50L

/**
 * Waits until the window shows something, for a screenshot of it.
 *
 * Another thread draws the window. On a busy computer that thread can lose the only frame, and the screenshot is a
 * picture of one colour. A screen that really is empty is not hidden: after the last try the test goes on with it.
 */
fun SemanticsNodeInteraction.whenDrawn(): SemanticsNodeInteraction = apply {
    val view = (fetchSemanticsNode().root as ViewRootForTest).view
    repeat(TRIES) {
        val picture = captureToImage().asAndroidBitmap()
        val row = IntArray(picture.width)
        val first = picture.getPixel(0, 0)
        for (y in 0 until picture.height) {
            picture.getPixels(row, 0, row.size, 0, y, row.size, 1)
            if (row.any { it != first }) return@apply
        }
        // A frame that was lost does not come again by itself.
        view.rootView.invalidate()
        view.invalidate()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(FRAME_MILLIS))
    }
}

/** The same for every window, such as a sheet above a screen. */
fun SemanticsNodeInteractionsProvider.whenDrawn() {
    val roots = onAllNodes(isRoot())
    repeat(roots.fetchSemanticsNodes().size) { roots[it].whenDrawn() }
}
