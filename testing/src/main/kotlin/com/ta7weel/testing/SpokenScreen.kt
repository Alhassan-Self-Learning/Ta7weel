package com.ta7weel.testing

import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.isRoot
import java.io.File

/**
 * What TalkBack reads on this screen, one line for each stop, in the order in which swiping goes through them.
 *
 * It comes from the same information that Android gives to TalkBack. The voice itself, its hints and the feeling of
 * swiping need a phone.
 */
fun SemanticsNodeInteractionsProvider.spokenLines(): List<String> =
    onAllNodes(isRoot()).fetchSemanticsNodes().zip(onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes())
        .flatMap { (stops, parts) ->
            val names = parts.withDescendants().associate { it.id to it.nameFromParts() }
            val settings = stops.withDescendants().associate { it.id to it.config }
            val seen = stopsIn(stops)
            seen.map { (id, info) -> spoken(info, names[id].orEmpty(), settings.getValue(id)) } +
                stops.belowTheEdge(seen.map { it.first }.toSet(), names)
        }

/** Keeps the lines of a screen in `build/spoken`, for a person to read. */
internal fun SemanticsNodeInteractionsProvider.keepSpoken(name: String) {
    if (!name.endsWith("_en") && !name.endsWith("_ar")) return
    val file = File("build/spoken/$name.txt").apply { parentFile?.mkdirs() }
    val lines = spokenLines()
    file.writeText(lines.joinToString("\n", postfix = "\n"))
    val nameless = lines.filter { NO_NAME in it }
    if (nameless.isNotEmpty()) throw AssertionError("TalkBack finds something without a name on $name: $nameless")
}

private fun stopsIn(root: SemanticsNode): List<Pair<Int, AccessibilityNodeInfo>> {
    val view = (root.root as ViewRootForTest).view
    val provider = checkNotNull(view.accessibilityNodeProvider) { "This window says nothing to TalkBack" }
    val nodes = root.withDescendants().drop(1).map { it.id }
        .mapNotNull { id -> provider.createAccessibilityNodeInfo(id)?.let { id to it } }.toMap()
    // Compose says for each node which one comes after it.
    val next = nodes.keys.associateWith { provider.nodeAfter(it, nodes.getValue(it)) }
    val hasBefore = next.values.filterNotNull().toSet()
    val ordered = nodes.keys.filter { it !in hasBefore }.flatMap { first ->
        generateSequence(first) { next[it] }.take(nodes.size).toList()
    }
    return ordered.distinct().map { it to nodes.getValue(it) }.filter { (_, info) -> info.isStop() }
}

/** Android hears of these only after scrolling, so they come from what the screen says about itself. */
private fun SemanticsNode.belowTheEdge(seen: Set<Int>, names: Map<Int, String>): List<String> {
    val edge = boundsInRoot
    return withDescendants().drop(1).filter { node ->
        val stops = node.config.isMergingSemanticsOfDescendants || SemanticsProperties.Text in node.config
        stops && node.id !in seen && (node.positionInRoot.y >= edge.bottom || node.boundsInRoot.isEmpty)
    }.map { node ->
        val role = node.config.getOrNull(SemanticsProperties.Role)
        val heading = "heading".takeIf { SemanticsProperties.Heading in node.config }
        listOfNotNull("After scrolling: ${names[node.id].orEmpty().ifBlank { NO_NAME }}", heading, role)
            .joinToString(" | ").replace('\n', ' ').replace(marks, "")
    }
}

private fun SemanticsNode.withDescendants(): List<SemanticsNode> =
    listOf(this) + children.flatMap { it.withDescendants() }

/** TalkBack puts the name of a row together from its parts, and leaves out what is a stop of its own. */
private fun SemanticsNode.nameFromParts(): String {
    val own = config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(", ")
        ?: config.getOrNull(SemanticsProperties.Text)?.joinToString(", ") { it.text }
    return own ?: children.filter { !it.config.isMergingSemanticsOfDescendants }.map { it.nameFromParts() }
        .filter { it.isNotBlank() }.joinToString(", ")
}

private fun AccessibilityNodeProvider.nodeAfter(id: Int, info: AccessibilityNodeInfo): Int? {
    addExtraDataToAccessibilityNodeInfo(id, info, TRAVERSAL_BEFORE, null)
    return info.extras.getInt(TRAVERSAL_BEFORE, View.NO_ID).takeIf { it != View.NO_ID }
}

private fun AccessibilityNodeInfo.isStop() = isScreenReaderFocusable || isClickable || isHeading

private fun spoken(node: AccessibilityNodeInfo, parts: String, settings: SemanticsConfiguration): String {
    val name = listOf(node.contentDescription, node.text, node.hintText, parts).firstOrNull { !it.isNullOrBlank() }
    val range = node.rangeInfo?.let { "range ${it.current} of ${it.max}" }
    val clicks = node.actionList.filter { it.label != null }.map { "action: ${it.label}" }
    return listOfNotNull(
        name?.toString()?.replace('\n', ' ') ?: NO_NAME,
        node.stateDescription,
        node.error?.let { "error: $it" },
        "heading".takeIf { node.isHeading },
        settings.getOrNull(SemanticsProperties.Role)?.toString() ?: "EditText".takeIf { node.isEditable },
        settings.getOrNull(SemanticsProperties.ToggleableState)?.let { "ticked: $it" },
        "selected".takeIf { node.isSelected },
        "disabled".takeIf { !node.isEnabled },
        range,
        "speaks by itself".takeIf { node.liveRegion != View.ACCESSIBILITY_LIVE_REGION_NONE }
    ).plus(clicks).joinToString(" | ").replace(marks, "")
}

private const val NO_NAME = "NO NAME"

/** Invisible signs for the direction of a text. Nobody hears them. */
private val marks = Regex("[\u200E\u200F\u2066-\u2069]")
private const val TRAVERSAL_BEFORE = "android.view.accessibility.extra.EXTRA_DATA_TEST_TRAVERSALBEFORE_VAL"
