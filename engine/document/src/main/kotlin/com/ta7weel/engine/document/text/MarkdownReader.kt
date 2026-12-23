package com.ta7weel.engine.document.text

import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.Code
import org.commonmark.node.Emphasis
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.Image
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Link
import org.commonmark.node.LinkReferenceDefinition
import org.commonmark.node.ListBlock
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.Text
import org.commonmark.node.ThematicBreak
import org.commonmark.parser.Parser

/** Turns Markdown into blocks. Pictures are not loaded, and only their description is kept. */
internal class MarkdownReader(private val fonts: DocumentFonts) {
    private val parser = Parser.builder().build()

    fun read(text: String): List<Block> = buildList {
        MarkdownTables.split(text).forEach { part ->
            when (part) {
                is MarkdownTables.Part.Text -> addAll(parser.parse(part.text), Place())

                is MarkdownTables.Part.Table -> add(
                    Block.Table(part.rows.map { row -> row.map { inline(parser.parse(it).firstChild) } })
                )
            }
        }
    }

    private data class Place(val indent: Int = 0, val quotes: Int = 0, val tight: Boolean = false)

    private fun MutableList<Block>.addAll(parent: Node, place: Place) =
        parent.children().forEach { add(it, place, marker = null) }

    private fun MutableList<Block>.add(node: Node, place: Place, marker: String?) {
        when (node) {
            is Heading -> add(heading(node, place, marker))

            is Paragraph -> add(
                Block.Text(
                    inline(node),
                    indent = place.indent,
                    marker = marker,
                    quotes = place.quotes,
                    after = if (place.tight) 2f else PARAGRAPH_GAP
                )
            )

            is BlockQuote -> addAll(
                node,
                place.copy(
                    indent = place.indent + TextWriter.QUOTE_INDENT,
                    quotes =
                        place.quotes + 1
                )
            )

            is ListBlock -> addItems(node, place)

            is FencedCodeBlock -> add(Block.Code(node.literal, place.indent))

            is IndentedCodeBlock -> add(Block.Code(node.literal, place.indent))

            is ThematicBreak -> add(Block.Rule)

            // Tags inside Markdown are shown as they are written, and never followed.
            is HtmlBlock -> add(Block.Code(node.literal, place.indent))

            is LinkReferenceDefinition -> Unit

            else -> addAll(node, place)
        }
    }

    private fun heading(node: Heading, place: Place, marker: String?): Block.Text {
        val size = HEADINGS[node.level - 1]
        return Block.Text(
            inline(node),
            size = size,
            bold = true,
            indent = place.indent,
            marker = marker,
            quotes = place.quotes,
            before = size * 0.8f,
            after = size * 0.35f,
            keepWithNext = true
        )
    }

    private fun MutableList<Block>.addItems(list: ListBlock, place: Place) {
        var number = (list as? OrderedList)?.markerStartNumber ?: 1
        val inside = place.copy(indent = place.indent + LIST_INDENT, tight = list.isTight)
        list.children().forEach { item ->
            val marker = if (list is BulletList) "•" else "${number++}."
            val parts = item.children().toList()
            if (parts.isEmpty()) {
                add(
                    Block.Text("\u00A0", indent = inside.indent, marker = marker, quotes = place.quotes)
                )
            }
            parts.forEachIndexed { index, part ->
                add(part, inside, marker.takeIf { index == 0 && part.canHaveMarker })
            }
        }
        if (list.isTight && place.indent == 0) {
            (lastOrNull() as? Block.Text)?.let { set(lastIndex, it.copy(after = PARAGRAPH_GAP)) }
        }
    }

    private val Node.canHaveMarker get() = this is Paragraph || this is Heading

    private fun inline(parent: Node?): CharSequence {
        val text = SpannableStringBuilder()
        parent?.children()?.forEach { text.add(it) }
        return text
    }

    private fun SpannableStringBuilder.add(node: Node) {
        when (node) {
            is Text -> {
                val start = length
                append(node.literal)
                strikeThrough(start)
            }

            is SoftLineBreak -> append(' ')

            is HardLineBreak -> append('\n')

            is Code -> styled(FaceSpan(fonts.mono)) { append(node.literal) }

            is Emphasis -> styled(StyleSpan(Typeface.ITALIC)) { addChildren(node) }

            is StrongEmphasis -> styled(FaceSpan(fonts.bold)) { addChildren(node) }

            is HtmlInline -> Unit

            is Image -> addChildren(node)

            is Link -> {
                val start = length
                styled(UnderlineSpan(), ForegroundColorSpan(LINK)) { addChildren(node) }
                val label = substring(start)
                val address = node.destination.orEmpty()
                // On paper nobody can tap a link, so its address has to be there to read.
                if (address.startsWith("http") && address != label) append(" (\u2066$address\u2069)")
            }

            else -> addChildren(node)
        }
    }

    /** Not part of the standard, but nearly every program knows it: `~~not this~~`. */
    private fun SpannableStringBuilder.strikeThrough(start: Int) {
        struck.findAll(substring(start)).toList().asReversed().forEach { match ->
            val from = start + match.range.first
            val to = start + match.range.last + 1
            setSpan(StrikethroughSpan(), from, to, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            delete(to - 2, to)
            delete(from, from + 2)
        }
    }

    private fun SpannableStringBuilder.addChildren(node: Node) = node.children().forEach { add(it) }

    private inline fun SpannableStringBuilder.styled(vararg spans: Any, content: () -> Unit) {
        val start = length
        content()
        spans.forEach { setSpan(it, start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
    }

    private fun Node.children(): Sequence<Node> = generateSequence(firstChild) { it.next }

    private companion object {
        val HEADINGS = listOf(22f, 18f, 15f, 13f, 12f, 11f)
        val struck = Regex("~~(?=\\S).+?~~")
        const val LIST_INDENT = 20
        const val PARAGRAPH_GAP = 7f
        const val LINK = 0xFF1F5F8B.toInt()
    }
}

/** Finds tables in Markdown. They are not part of its standard, but most programs write and show them. */
internal object MarkdownTables {
    sealed interface Part {
        data class Text(val text: String) : Part

        data class Table(val rows: List<List<String>>) : Part
    }

    private val divider = Regex("^ {0,3}\\|?\\s*:?-+:?\\s*(\\|\\s*:?-+:?\\s*)*\\|?\\s*$")
    private val fence = Regex("^ {0,3}(```+|~~~+).*")

    fun split(text: String): List<Part> {
        val lines = text.split('\n')
        val parts = mutableListOf<Part>()
        val plain = mutableListOf<String>()
        var openFence: String? = null
        var index = 0
        fun endPlain() {
            if (plain.isNotEmpty()) parts += Part.Text(plain.joinToString("\n"))
            plain.clear()
        }
        while (index < lines.size) {
            val line = lines[index]
            val mark = fence.matchEntire(line)?.groupValues?.get(1)
            when {
                openFence == null -> openFence = mark
                mark != null && mark.startsWith(openFence) -> openFence = null
            }
            val next = lines.getOrNull(index + 1).orEmpty()
            val isHead = openFence == null && mark == null && '|' in line && '|' in next && divider.matches(next) &&
                cells(line).size == cells(next).size && !line.startsWith("    ")
            if (!isHead) {
                plain += line
                index++
                continue
            }
            endPlain()
            val columns = cells(line).size
            val rows = mutableListOf(cells(line))
            index += 2
            while (index < lines.size && lines[index].isNotBlank() && '|' in lines[index]) {
                rows += cells(lines[index]).let { row -> List(columns) { row.getOrElse(it) { "" } } }
                index++
            }
            parts += Part.Table(rows)
        }
        endPlain()
        return parts
    }

    private fun cells(line: String): List<String> {
        val inside = line.trim().removePrefix("|").let {
            if (it.endsWith("|") &&
                !it.endsWith("\\|")
            ) {
                it.dropLast(1)
            } else {
                it
            }
        }
        return inside.split(Regex("(?<!\\\\)\\|")).map { it.trim().replace("\\|", "|") }
    }
}
