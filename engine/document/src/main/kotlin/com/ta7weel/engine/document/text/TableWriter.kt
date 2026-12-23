package com.ta7weel.engine.document.text

import android.graphics.Color
import android.graphics.Paint
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint

/** Draws a table. A row that does not fit goes on on the next page, and so do columns that do not fit. */
internal class TableWriter(
    private val flow: PageFlow,
    private val fonts: DocumentFonts,
    private val rtl: Boolean,
    private val onRow: (Int, Int) -> Unit = { _, _ -> }
) {
    private val body = fonts.paint(SIZE)
    private val head = fonts.paint(SIZE, bold = true)
    private val line = Paint().apply {
        color = Color.rgb(0xCF, 0xD4, 0xD9)
        strokeWidth = 0.5f
    }
    private val fill = Paint().apply { color = Color.rgb(0xE9, 0xEE, 0xEC) }

    fun write(rows: List<List<CharSequence>>) {
        val widths = naturalWidths(rows, body, head)
        if (widths.isEmpty()) return
        val groups = columnGroups(widths, flow.width)
        val steps = rows.size * groups.size
        groups.forEachIndexed { index, group ->
            if (index > 0) flow.breakPage()
            flow.gap(GAP)
            rows.forEachIndexed { row, cells ->
                val columns = group.map { (column, width) -> cells.getOrElse(column) { "" } to width }
                if (row == 0) header(columns) else row(columns) { header(headerOf(rows, group)) }
                onRow(index * rows.size + row + 1, steps)
            }
            flow.gap(GAP)
        }
    }

    private fun headerOf(rows: List<List<CharSequence>>, group: List<Column>) =
        group.map { (column, width) -> rows.first().getOrElse(column) { "" } to width }

    /** Repeated on every page. One that fills half a page is not a row of names, and is written once like the others. */
    private fun header(cells: List<Pair<CharSequence, Float>>) {
        val open = cells.map { (text, width) -> OpenCell(text, width, head) }
        val height = open.maxOf { it.height } + 2 * PADDING
        if (height > flow.room && !flow.isFresh) flow.breakPage()
        if (height > flow.room / 2) {
            row(cells) {}
            return
        }
        flow.canvas.drawRect(flow.margin, flow.y, flow.margin + flow.width, flow.y + height, fill)
        draw(open, height)
    }

    private fun row(cells: List<Pair<CharSequence, Float>>, onNewPage: () -> Unit) {
        val open = cells.map { (text, width) -> OpenCell(text, width, body) }
        do {
            val needed = open.maxOf { it.height } + 2 * PADDING
            // A row stays whole if a page can hold it.
            if (needed > flow.room && !flow.isFresh && (needed <= flow.pageRoom || flow.room < SIZE * 4)) {
                flow.breakPage()
                onNewPage()
            }
            val room = flow.room - 2 * PADDING
            open.forEach { it.take(room) }
            draw(open, open.maxOf { it.taken } + 2 * PADDING)
            open.forEach { it.next() }
            val more = open.any { !it.isDone }
            if (more) {
                flow.breakPage()
                onNewPage()
            }
        } while (more)
    }

    private fun draw(cells: List<OpenCell>, height: Float) {
        var at = 0f
        cells.forEach { cell ->
            val left = if (rtl) flow.margin + flow.width - at - cell.width else flow.margin + at
            cell.layout?.let { flow.canvas.draw(it, left + PADDING, flow.y + PADDING) }
            at += cell.width
        }
        flow.advance(height)
        flow.canvas.drawLine(flow.margin, flow.y, flow.margin + flow.width, flow.y, line)
    }

    /** The part of a cell that is not drawn yet. */
    private inner class OpenCell(private val text: CharSequence, val width: Float, private val paint: TextPaint) {
        private var from = 0
        private var to = text.length
        private val direction =
            if (rtl) TextDirectionHeuristics.FIRSTSTRONG_RTL else TextDirectionHeuristics.FIRSTSTRONG_LTR

        /** What is drawn now. */
        var layout: StaticLayout? = lay(from, to)
            private set
        val height get() = layout?.height?.toFloat() ?: 0f
        val taken get() = height
        val isDone get() = from >= text.length

        fun take(room: Float) {
            val all = layout ?: return
            val lines = all.linesWithin(room).coerceAtLeast(1)
            if (lines < all.lineCount) {
                to = all.getLineEnd(lines - 1)
                layout = lay(from, text.endWithoutBreak(from, to))
            }
        }

        fun next() {
            from = to
            to = text.length
            layout = lay(from, to)
        }

        private fun lay(from: Int, to: Int): StaticLayout? {
            if (from >= to) return null
            val inside = width - 2 * PADDING
            val natural = layout(text, from, to, paint, inside, direction)
            // Everything in a column starts on the same side, whatever language it is in.
            return if (natural.isRtl == rtl) {
                natural
            } else {
                layout(text, from, to, paint, inside, direction, Layout.Alignment.ALIGN_OPPOSITE)
            }
        }
    }

    internal data class Column(val index: Int, val width: Float)

    companion object {
        private const val SIZE = 9f
        private const val PADDING = 4f
        private const val GAP = 6f
        private const val MEASURED_ROWS = 2_000

        /** A column with a long text gets at most this, and the text goes on in the next line. */
        private const val WIDEST = 260f

        /** Narrower columns would break most words. The table then needs more pages instead. */
        private const val NARROWEST = 56f

        fun naturalWidths(rows: List<List<CharSequence>>, fonts: DocumentFonts) =
            naturalWidths(rows, fonts.paint(SIZE), fonts.paint(SIZE, bold = true))

        private fun naturalWidths(rows: List<List<CharSequence>>, body: TextPaint, head: TextPaint): List<Float> {
            val widths = MutableList(rows.maxOfOrNull { it.size } ?: 0) { 0f }
            rows.take(MEASURED_ROWS).forEachIndexed { row, cells ->
                cells.forEachIndexed { column, cell ->
                    if (widths[column] < WIDEST && cell.isNotEmpty()) {
                        // One more than measured, because the layout works with whole points.
                        val width = Layout.getDesiredWidth(cell, if (row == 0) head else body) + 2 * PADDING + 1
                        widths[column] = maxOf(widths[column], minOf(width, WIDEST))
                    }
                }
            }
            return widths.map { it.coerceAtLeast(2 * PADDING + 1) }
        }

        /** Shares the page between the columns. Each list in the result is a table of its own. */
        fun columnGroups(natural: List<Float>, page: Float): List<List<Column>> {
            if (natural.sum() <= page) {
                val extra = (page - natural.sum()) / natural.size
                return listOf(natural.mapIndexed { index, width -> Column(index, width + extra) })
            }
            // The narrow ones keep their width. The wide ones share what is left.
            var limit = page / natural.size
            repeat(natural.size) {
                val narrow = natural.filter { it <= limit }
                val wide = natural.size - narrow.size
                if (wide > 0) limit = (page - narrow.sum()) / wide
            }
            if (limit >= NARROWEST) {
                return listOf(natural.mapIndexed { index, width -> Column(index, minOf(width, limit)) })
            }
            val groups = mutableListOf(mutableListOf<Column>())
            natural.forEachIndexed { index, width ->
                val column = Column(index, minOf(width, page / 3))
                if (groups.last().sumOf { it.width.toDouble() } + column.width > page) groups += mutableListOf<Column>()
                groups.last() += column
            }
            return groups
        }
    }
}
