package com.ta7weel.engine.document.text

import android.graphics.Canvas
import android.graphics.pdf.PdfDocument
import java.io.File

/**
 * Pages of a new PDF, drawn by Android. Letters stay letters, so the text can be searched and copied.
 *
 * Android keeps every page in memory until the PDF is written. A long text is therefore written in several parts.
 */
internal class PdfSheets(override val width: Int, override val height: Int, private val newPart: () -> File) :
    Sheets,
    AutoCloseable {
    private var document = PdfDocument()
    private var page: PdfDocument.Page? = null
    private var pagesInPart = 0
    private val written = mutableListOf<File>()

    override fun start(): Canvas {
        val description = PdfDocument.PageInfo.Builder(
            width,
            height,
            written.size * PART_PAGES + pagesInPart + 1
        ).create()
        return document.startPage(description).also { page = it }.canvas
    }

    override fun finish() {
        document.finishPage(checkNotNull(page) { "No page is open" })
        page = null
        if (++pagesInPart == PART_PAGES) {
            writePart()
            document = PdfDocument()
        }
    }

    private fun writePart() {
        val file = newPart()
        file.outputStream().buffered().use(document::writeTo)
        document.close()
        written += file
        pagesInPart = 0
    }

    /** All parts in their order. */
    fun complete(): List<File> {
        if (pagesInPart > 0) writePart()
        return written
    }

    override fun close() {
        page?.let(document::finishPage)
        page = null
        document.close()
    }

    private companion object {
        const val PART_PAGES = 100
    }
}
