package com.ta7weel.engine.document

import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.engine.api.PagePick
import com.ta7weel.engine.document.PdfFiles.Companion.mayCopy
import com.ta7weel.engine.document.text.ReadingOrder
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.File
import java.util.concurrent.CancellationException

/** Takes the text out of a PDF. It does not read what is only a picture of text, and says so. */
internal class PdfText(private val files: PdfFiles, private val checkStop: () -> Unit) {
    fun write(source: LocalPdf, pages: List<PagePick>?, output: File, onPage: (Int, Int) -> Unit) {
        var found = false
        files.open(source).use { document ->
            if (!document.currentAccessPermission.mayCopy) {
                throw FileProblem(ErrorCode.NotAllowed, "The author does not allow copying")
            }
            val order = pages?.map { it.page } ?: (0 until document.numberOfPages).toList()
            val stripper = LevelText()
            output.bufferedWriter().use { writer ->
                order.forEachIndexed { index, page ->
                    checkStop()
                    val text = try {
                        stripper.textOf(document, page).trim('\n', '\r', ' ', '\u000C')
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: RuntimeException) {
                        throw FileProblem(ErrorCode.DamagedFile, "A page cannot be read", e)
                    }
                    if (text.any { !it.isWhitespace() && it != '\uFFFD' }) {
                        if (found) writer.write("\n\n")
                        writer.write(text)
                        found = true
                    }
                    onPage(index + 1, order.size)
                }
                if (found) writer.write("\n")
            }
        }
        if (!found) throw FileProblem(ErrorCode.NoText, "The PDF has no text")
    }
}

/**
 * Reads the text of one page.
 *
 * PdfBox takes lines apart when a page is turned in another way than what is written on it. A page that lies can be made
 * in two ways, so the letters themselves tell how the page has to be turned.
 */
private class LevelText : PDFTextStripper() {
    private val directions = mutableMapOf<Int, Int>()
    private val line = StringBuilder()
    private val signs = mutableListOf<TextPosition>()

    init {
        lineSeparator = "\n"
    }

    fun textOf(document: PDDocument, page: Int): String {
        startPage = page + 1
        endPage = page + 1
        directions.clear()
        line.clear()
        signs.clear()
        document.getPage(page).rotation = 0
        val text = getText(document)
        val usual = directions.maxByOrNull { it.value }?.key ?: 0
        if (usual == 0) return text
        document.getPage(page).rotation = usual
        return getText(document)
    }

    override fun writeString(text: String, textPositions: List<TextPosition>) {
        line.append(text)
        signs += textPositions
    }

    override fun writeWordSeparator() {
        line.append(wordSeparator)
    }

    private fun endLine() {
        val hasArabic = signs.any { ReadingOrder.isFromTheRight(it.unicode) }
        if (line.isNotEmpty()) writeString(if (hasArabic) ReadingOrder.ofLine(asSeen()) else line.toString())
        line.clear()
        signs.clear()
    }

    /** From left to right. A program can draw the parts of a mixed line in any order, and Android does. */
    private fun asSeen() = buildString {
        var last: TextPosition? = null
        for (sign in signs.sortedBy { it.xDirAdj }) {
            val before = last
            if (before != null && before.unicode.isNotBlank() && sign.unicode.isNotBlank()) {
                val gap = sign.xDirAdj - before.xDirAdj - before.widthDirAdj
                if (gap > sign.widthOfSpace * SHARE_OF_SPACE) append(' ')
            }
            append(ReadingOrder.ofSign(sign.unicode))
            last = sign
        }
    }

    override fun writeLineSeparator() {
        endLine()
        super.writeLineSeparator()
    }

    override fun writeParagraphStart() {
        endLine()
        super.writeParagraphStart()
    }

    override fun writeParagraphEnd() {
        endLine()
        super.writeParagraphEnd()
    }

    override fun writePageEnd() {
        endLine()
        super.writePageEnd()
    }

    override fun processTextPosition(text: TextPosition) {
        directions.merge(text.dir.toInt(), 1, Int::plus)
        super.processTextPosition(text)
    }

    private companion object {
        /** Words are apart when this much of a space is between them. PdfBox uses the same. */
        const val SHARE_OF_SPACE = 0.5f
    }
}
