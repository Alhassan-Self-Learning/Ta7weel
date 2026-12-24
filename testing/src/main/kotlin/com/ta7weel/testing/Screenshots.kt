package com.ta7weel.testing

import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage

/** Compares the content with its approved picture in `src/test/screenshots`. [name] is the file without `.png`. */
fun SemanticsNodeInteractionsProvider.assertLooksLike(name: String) {
    val content = onRoot()
    content.fetchSemanticsNode().drawAgain()
    keepSpoken(name)
    content.captureRoboImage(fileOf(name))
}

/** The same for everything on the screen, with sheets and what is behind them. */
@OptIn(ExperimentalRoborazziApi::class)
fun SemanticsNodeInteractionsProvider.assertScreenLooksLike(name: String) {
    onAllNodes(isRoot()).fetchSemanticsNodes().forEach(SemanticsNode::drawAgain)
    keepSpoken(name)
    captureScreenRoboImage(fileOf(name))
}

private fun fileOf(name: String) = "src/test/screenshots/$name.png"

/**
 * Robolectric does not draw frames. A picture shows what each view recorded when it was last asked to draw, and some
 * views, mostly around a scrolling area, are not asked again after a change. The picture is then an empty window.
 */
internal fun SemanticsNode.drawAgain() = (root as ViewRootForTest).view.rootView.invalidateAll()

private fun View.invalidateAll() {
    invalidate()
    if (this is ViewGroup) repeat(childCount) { getChildAt(it).invalidateAll() }
}
