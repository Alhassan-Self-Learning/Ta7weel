package com.ta7weel.engine.office

import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.ErrorCode
import java.io.Closeable
import java.io.File
import java.io.FilterOutputStream
import java.io.OutputStream

/** Writes the blocks of a document one after the other. */
internal abstract class BlockWriter(output: File, checkStop: () -> Unit) : Closeable {
    protected val out = StoppableStream(output.outputStream(), checkStop).bufferedWriter()
    private var size = 0L

    /** Numbers of lists and slides alone are no text. */
    var hasText = false
        private set

    fun add(block: Block) {
        // Asked before anything goes through the block, because that alone could take years.
        size += block.size
        if (size > MOST_CHARACTERS) throw FileProblem(ErrorCode.TooLarge, "The document has too much text")
        if (!hasText) hasText = hasText(block)
        write(block)
    }

    private fun hasText(block: Block): Boolean = when (block) {
        is Block.Paragraph -> !block.isBlank
        is Block.Table -> block.rows.any { row -> row.any { cell -> cell?.blocks.orEmpty().any(::hasText) } }
        is Block.Slide -> false
    }

    protected abstract fun write(block: Block)

    override fun close() = out.close()

    private companion object {
        const val MOST_CHARACTERS = 300_000_000L
    }
}

/** One block can be long, so a cancelled job has to end in the middle of it. */
private class StoppableStream(output: OutputStream, private val checkStop: () -> Unit) : FilterOutputStream(output) {
    override fun write(bytes: ByteArray, offset: Int, length: Int) {
        checkStop()
        out.write(bytes, offset, length)
    }
}

/** One line for each paragraph and for each row of a table, whose cells are divided by tabs. */
internal class PlainWriter(output: File, checkStop: () -> Unit) : BlockWriter(output, checkStop) {
    private var isFirst = true
    private var gap = false

    override fun write(block: Block) = when (block) {
        is Block.Paragraph -> {
            if (block.heading > 0) gap = true
            if (block.isBlank) gap = true else line(lineOf(block))
        }

        is Block.Table -> {
            gap = true
            block.rows.forEach { row -> line(row.joinToString("\t") { cell -> cell?.let(::inOneLine).orEmpty() }) }
            gap = true
        }

        is Block.Slide -> {
            gap = true
            line("— ${block.number} —")
        }
    }

    private fun line(text: String) {
        if (gap && !isFirst) out.write("\n")
        gap = false
        isFirst = false
        out.write(text)
        out.write("\n")
    }

    private fun lineOf(paragraph: Block.Paragraph): String {
        val mark = paragraph.mark ?: return paragraph.text
        val label = if (mark.label.isEmpty()) "" else "${mark.label} "
        return "  ".repeat(mark.level) + label + paragraph.text
    }

    /** A table keeps its shape only when a cell has no line ends and no tabs. */
    private fun inOneLine(cell: Cell): String = cell.blocks.joinToString(" ") { block ->
        when (block) {
            is Block.Paragraph -> lineOf(block)

            is Block.Table -> block.rows.joinToString(" ") { row ->
                row.filterNotNull().joinToString(" ", transform = ::inOneLine)
            }

            is Block.Slide -> ""
        }
    }.replace(spaces, " ").trim()

    private companion object {
        val spaces = Regex("\\s+")
    }
}

/** One page that needs nothing else. It has no scripts and loads nothing. */
internal class HtmlWriter(output: File, checkStop: () -> Unit) : BlockWriter(output, checkStop) {
    /** The title stands at the top of the file, and is only known after the first heading. */
    private var waiting: MutableList<Block>? = mutableListOf()

    override fun write(block: Block) {
        val first = waiting
        if (first == null) {
            body(block)
            return
        }
        first += block
        val isHeading = block is Block.Paragraph && block.heading > 0 && !block.isBlank
        if (first.size == MOST_WAITING || isHeading) begin(first)
    }

    private fun begin(blocks: List<Block>) {
        waiting = null
        val paragraphs = blocks.filterIsInstance<Block.Paragraph>().filterNot { it.isBlank }
        val title = (paragraphs.find { it.heading > 0 } ?: paragraphs.firstOrNull())?.text.orEmpty()
        val short = title.replace(Regex("\\s+"), " ").trim().let {
            if (it.length >
                MOST_TITLE
            ) {
                it.take(MOST_TITLE) + "…"
            } else {
                it
            }
        }
        out.write(
            "<!DOCTYPE html>\n<html>\n<head>\n<meta charset=\"utf-8\">\n" +
                "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n" +
                "<title>${escape(short)}</title>\n<style>$STYLE</style>\n</head>\n<body>\n"
        )
        blocks.forEach(::body)
    }

    private fun body(block: Block): Unit = when (block) {
        is Block.Paragraph -> if (!block.isBlank) paragraph(block) else Unit
        is Block.Table -> table(block)
        is Block.Slide -> out.write("<hr>\n<p class=\"slide\">${block.number}</p>\n")
    }

    private fun paragraph(block: Block.Paragraph) {
        val tag = if (block.heading > 0) "h${block.heading.coerceAtMost(6)}" else "p"
        val direction = if (block.isRightToLeft) "rtl" else "auto"
        val style = block.mark?.level?.takeIf { it > 0 }?.let { " style=\"margin-inline-start:${it * 2}em\"" }.orEmpty()
        out.write("<$tag dir=\"$direction\"$style>")
        block.mark?.label?.takeIf { it.isNotEmpty() }?.let { out.write("${escape(it)} ") }
        block.runs.forEach { run ->
            var text = escape(run.text).replace("\n", "<br>")
            if (run.italic) text = "<i>$text</i>"
            if (run.bold) text = "<b>$text</b>"
            if (run.link != null) text = "<a href=\"${escape(run.link)}\" rel=\"noreferrer\">$text</a>"
            out.write(text)
        }
        out.write("</$tag>\n")
    }

    private fun table(table: Block.Table) {
        out.write("<table dir=\"auto\">\n")
        for (row in table.rows) {
            out.write("<tr>")
            for (cell in row.filterNotNull()) {
                val columns = if (cell.columns > 1) " colspan=\"${cell.columns}\"" else ""
                val rows = if (cell.rows > 1) " rowspan=\"${cell.rows}\"" else ""
                out.write("<td$columns$rows>")
                cell.blocks.forEach(::body)
                out.write("</td>")
            }
            out.write("</tr>\n")
        }
        out.write("</table>\n")
    }

    private fun escape(text: String) =
        text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    override fun close() {
        waiting?.let(::begin)
        out.write("</body>\n</html>\n")
        super.close()
    }

    private companion object {
        const val MOST_WAITING = 40
        const val MOST_TITLE = 80
        const val STYLE = "body{font-family:sans-serif;line-height:1.5;max-width:48em;margin:auto;padding:1em}" +
            "p,h1,h2,h3,h4,h5,h6{white-space:pre-wrap}table{border-collapse:collapse;margin:1em 0}" +
            "td{border:1px solid #999;padding:.3em .6em;vertical-align:top}td p{margin:0}.slide{color:#666}"
    }
}
