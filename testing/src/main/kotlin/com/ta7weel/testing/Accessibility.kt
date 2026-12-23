package com.ta7weel.testing

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.isRoot
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.pow

/** The least contrast between text and what is behind it. */
const val MIN_TEXT_CONTRAST = 4.5

/** The smallest side of anything that can be tapped, in dp. */
const val MIN_TOUCH_DP = 48f

/**
 * Fails when something on screen is too small to tap, has no name for TalkBack, or is too faint to read.
 *
 * Contrast is measured from the drawn pixels, so it sees the colours that really end up on screen.
 */
fun SemanticsNodeInteractionsProvider.assertAccessible() {
    val problems = accessibilityProblems()
    if (problems.isNotEmpty()) {
        throw AssertionError(problems.joinToString("\n", prefix = "Accessibility problems:\n"))
    }
}

/** One readable line for each problem in every open window. A bottom sheet is a window of its own. */
fun SemanticsNodeInteractionsProvider.accessibilityProblems(): List<String> {
    val merged = onAllNodes(isRoot())
    val unmerged = onAllNodes(isRoot(), useUnmergedTree = true)
    val windows = merged.fetchSemanticsNodes().size
    return (0 until windows).flatMap { window ->
        val controls = merged[window].fetchSemanticsNode().descendants().filter(::isControl)
        val texts = unmerged[window].fetchSemanticsNode().descendants().filter(::isReadableText)
        // The window under a sheet can be empty, and then it has no size to draw.
        val pixels by lazy { merged[window].fetchSemanticsNode().drawWindow() }
        controls.mapNotNull(::touchProblem) +
            controls.mapNotNull(::nameProblem) +
            texts.mapNotNull { contrastProblem(it, pixels) }
    }
}

/** Draws the window this root belongs to. Capturing the screen instead would mix a sheet with what is behind it. */
private fun SemanticsNode.drawWindow(): Bitmap {
    drawAgain()
    val view = (root as ViewRootForTest).view
    return Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
}

private fun SemanticsNode.descendants(): List<SemanticsNode> = children.flatMap { listOf(it) + it.descendants() }

private fun isControl(node: SemanticsNode) =
    SemanticsActions.OnClick in node.config || SemanticsActions.SetText in node.config

private fun touchProblem(node: SemanticsNode): String? {
    // The laid-out size. Compose stretches touch areas by itself, but only where nothing else is close.
    val density = node.layoutInfo.density.density
    val width = node.size.width / density
    val height = node.size.height / density
    if (width >= MIN_TOUCH_DP - 0.5f && height >= MIN_TOUCH_DP - 0.5f) return null
    return "${node.label()} is ${width.toInt()} x ${height.toInt()} dp. It must be at least 48 x 48."
}

private fun nameProblem(node: SemanticsNode): String? =
    if (node.label().isBlank()) "A control at ${node.boundsInRoot} has no name for TalkBack." else null

private fun SemanticsNode.label(): String {
    val texts = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
    val descriptions = config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
    return (descriptions + texts).joinToString(" ")
}

private fun isReadableText(node: SemanticsNode): Boolean {
    val text = node.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()
    val disabled = generateSequence(node) { it.parent }.any { SemanticsProperties.Disabled in it.config }
    return text.isNotBlank() && !disabled && node.boundsInRoot.height >= node.size.height && node.size.height > 0
}

private fun contrastProblem(node: SemanticsNode, pixels: Bitmap): String? {
    val contrast = measureContrast(pixels, node.boundsInRoot) ?: return null
    if (contrast >= MIN_TEXT_CONTRAST) return null
    return "\"${node.label()}\" has a contrast of ${"%.1f".format(
        Locale.ROOT,
        contrast
    )}. It must be at least $MIN_TEXT_CONTRAST."
}

/** Compares the most common colour in [area], which is the background, with the colour furthest from it. */
private fun measureContrast(pixels: Bitmap, area: Rect): Double? {
    val left = floor(area.left).toInt().coerceAtLeast(0)
    val top = floor(area.top).toInt().coerceAtLeast(0)
    val width = ceil(area.right).toInt().coerceAtMost(pixels.width) - left
    val height = ceil(area.bottom).toInt().coerceAtMost(pixels.height) - top
    if (width <= 0 || height <= 0) return null
    val colors = IntArray(width * height).also { pixels.getPixels(it, 0, width, left, top, width, height) }
    val counts = colors.asIterable().groupingBy { it }.eachCount()
    val background = luminance(counts.maxBy { it.value }.key)
    return counts.keys.maxOf { contrastRatio(luminance(it), background) }
}

/** The WCAG contrast ratio between two opaque colours, from 1 to 21. */
fun contrastRatio(first: Int, second: Int): Double = contrastRatio(luminance(first), luminance(second))

private fun contrastRatio(first: Double, second: Double) = (maxOf(first, second) + 0.05) / (minOf(first, second) + 0.05)

private fun luminance(color: Int): Double {
    fun channel(shift: Int): Double {
        val value = (color shr shift and 0xFF) / 255.0
        return if (value <= 0.03928) value / 12.92 else ((value + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
}
