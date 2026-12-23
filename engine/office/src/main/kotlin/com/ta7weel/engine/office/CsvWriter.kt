package com.ta7weel.engine.office

import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.ErrorCode
import java.io.BufferedWriter
import java.io.File

internal fun tooManyCells() = FileProblem(ErrorCode.TooLarge, "The table has too many cells")

/**
 * Writes one sheet as CSV that Excel, LibreOffice and other programs read: UTF-8 with its mark, commas, and quotes
 * where they are needed. The mark is what tells Excel that the file has Arabic letters.
 *
 * How wide the table is shows only at its end, so the rows first go into [work].
 */
internal class CsvWriter(private val work: File, private val mostCells: Int = 20_000_000) {
    private val out = work.bufferedWriter()

    /** How many cells each row has. A sheet has at most about a million rows. */
    private var widths = IntArray(1024)
    private var rows = 0
    private var width = 0
    private var cells = 0L
    private var characters = 0L

    val isEmpty get() = rows == 0

    /** [row] counts from zero, and rows without text can be left out. [values] ends with a value that has text. */
    fun add(row: Int, values: List<String>) {
        while (rows < row) endRow(0)
        values.forEachIndexed { index, value ->
            if (index > 0) out.write(",")
            val text = value.replace("\u0000", "")
            characters += text.length
            if (text.any { it in special }) out.write("\"${text.replace("\"", "\"\"")}\"") else out.write(text)
        }
        cells += values.size
        // A short text that ten thousand cells share takes little room in the file of the table, and much in this one.
        if (cells > mostCells || characters > MOST_CHARACTERS) throw tooManyCells()
        endRow(values.size)
    }

    private fun endRow(size: Int) {
        if (rows == widths.size) widths = widths.copyOf(rows * 2)
        widths[rows++] = size
        width = maxOf(width, size)
        out.write(END)
    }

    /** Gives every row the same number of cells, unless that would be a huge file with nearly nothing in it. */
    fun finish(output: File) {
        out.close()
        val fills = width.toLong() * rows <= mostCells
        work.bufferedReader().use { from ->
            output.bufferedWriter().use { to ->
                to.write("\uFEFF")
                var row = 0
                val buffer = CharArray(64 * 1024)
                while (true) {
                    val read = from.read(buffer)
                    if (read < 0) break
                    var start = 0
                    for (index in 0 until read) {
                        if (buffer[index].code != 0) continue
                        to.write(buffer, start, index - start)
                        start = index + 1
                        if (fills) to.fill(row)
                        to.write("\r\n")
                        row++
                    }
                    to.write(buffer, start, read - start)
                }
            }
        }
        work.delete()
    }

    private fun BufferedWriter.fill(row: Int) {
        // An empty row has one cell without a comma, as every row has one more cell than it has commas.
        repeat(width - widths[row].coerceAtLeast(1)) { write(",") }
    }

    fun close() = out.close()

    private companion object {
        /** No value has this sign, so it can stand between the rows. */
        const val END = "\u0000"
        const val MOST_CHARACTERS = 300_000_000L
        val special = setOf(',', '"', '\n', '\r', ';', '\t')
    }
}
