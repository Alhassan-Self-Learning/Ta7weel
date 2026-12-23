package com.ta7weel.engine.document.text

import com.ta7weel.core.model.FileFormat

/** Knows how each kind of text file goes onto pages. */
internal class TextPages(private val fonts: DocumentFonts, private val checkStop: () -> Unit = {}) {
    /**
     * Draws [text] on the sheets that [newSheets] makes. It is told whether the pages should lie on their side.
     *
     * [onPart] gets how much is done and how much there is.
     */
    fun write(
        text: String,
        format: FileFormat,
        margin: Int,
        newSheets: (lying: Boolean) -> Sheets,
        onPart: (Int, Int) -> Unit = { _, _ -> }
    ) {
        val rtl = startsRtl(text)
        when (format) {
            FileFormat.Csv -> table(text, margin, newSheets, onPart)

            FileFormat.Markdown -> {
                val blocks = MarkdownReader(fonts).read(text)
                pages(newSheets(false), margin, rtl) { writer ->
                    blocks.forEachIndexed { index, block ->
                        writer.write(block)
                        onPart(index + 1, blocks.size)
                    }
                }
            }

            else -> pages(newSheets(false), margin, rtl) { writer -> lines(text, writer, onPart) }
        }
    }

    /** For a web page that Android could not print: its text, in the sizes that its tags ask for. */
    fun write(text: CharSequence, margin: Int, sheets: Sheets) =
        pages(sheets, margin, startsRtl(text)) { it.write(Block.Text(text)) }

    private fun pages(sheets: Sheets, margin: Int, rtl: Boolean, content: (TextWriter) -> Unit) {
        val flow = PageFlow(sheets, margin.toFloat())
        content(TextWriter(flow, fonts, rtl, checkStop))
        flow.end()
    }

    /** Every line is a paragraph of its own, because it can be in another language than the one before. */
    private fun lines(text: String, writer: TextWriter, onPart: (Int, Int) -> Unit) {
        var done = 0
        text.lineSequence().forEach { line ->
            checkStop()
            // A form feed is how old programs start a new page.
            writer.write(Block.Text(line.replace("\u000C", "").expandTabs(), after = LINE_GAP))
            done += line.length + 1
            onPart(minOf(done, text.length), text.length)
        }
    }

    private fun table(text: String, margin: Int, newSheets: (Boolean) -> Sheets, onPart: (Int, Int) -> Unit) {
        val rows = CsvReader.read(text, checkStop)
        val natural = TableWriter.naturalWidths(rows, fonts).sum()
        // The usual sheet of paper is about 600 points wide. Only a table that does not fit is worth turning it.
        val sheets = newSheets(natural > PORTRAIT_WIDTH - 2 * margin)
        val flow = PageFlow(sheets, margin.toFloat())
        val rtl = rows.firstOrNull()?.let { startsRtl(it.joinToString(" ")) } ?: false
        TableWriter(flow, fonts, rtl) { row, all ->
            checkStop()
            onPart(row, all)
        }.write(rows)
        flow.end()
    }

    /** Text that was lined up with tabs stays lined up only in letters of one width. A gap is enough here. */
    private fun String.expandTabs() = if ('\t' in this) replace("\t", "    ") else this

    private companion object {
        const val LINE_GAP = 2f
        const val PORTRAIT_WIDTH = 595
    }
}
