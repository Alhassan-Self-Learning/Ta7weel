package com.ta7weel.engine.document.text

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.ta7weel.core.model.FileFormat
import com.ta7weel.testing.DocumentSamples
import com.ta7weel.testing.assertSameInk
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Compares pages with the approved ones in `src/test/pages`. Look at every new one before it is committed. */
@RunWith(RobolectricTestRunner::class)
class TextPagesTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val samples = DocumentSamples(context)
    private val fonts = testFonts(context)

    private fun draw(text: String, format: FileFormat, height: Int = 842): List<Bitmap> {
        var sheets: PictureSheets? = null
        TextPages(fonts).write(text, format, 54, { lying ->
            (if (lying) PictureSheets(842, 595) else PictureSheets(595, height)).also { sheets = it }
        })
        return checkNotNull(sheets).pages
    }

    private fun assertApproved(name: String, page: Bitmap) {
        val approved = File("src/test/pages/$name.png")
        val actual = File("build/pages/$name.png").apply { checkNotNull(parentFile).mkdirs() }
        actual.outputStream().use { page.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("There is no approved $name. The new one is in ${actual.absolutePath}", approved.exists())
        assertSameInk(BitmapFactory.decodeFile(approved.path), page, name, within = 1, share = 0.98)
    }

    @Test
    fun arabicAndEnglishAreJoinedAndInOrder() {
        val pages = draw(samples.text("mixed.txt"), FileFormat.Txt)
        assertEquals(1, pages.size)
        assertApproved("mixed-text", pages.single())
    }

    /** Without this, nobody would know that the comparison sees what it is there for. */
    @Test
    fun lettersThatAreNotJoinedOrInAnotherOrderAreNoticed() {
        val text = samples.text("mixed.txt")
        val good = draw(text, FileFormat.Txt).single()
        val word = "المتصلة"
        assertTrue(word in text)
        for (bad in listOf(word.toList().joinToString("\u200C"), word.reversed())) {
            val page = draw(text.replace(word, bad), FileFormat.Txt).single()
            assertThrows(AssertionError::class.java) { assertSameInk(good, page, "Changed", within = 2, share = 0.9) }
        }
    }

    @Test
    fun markdown() {
        val pages = draw(samples.text("notes.md"), FileFormat.Markdown)
        assertEquals(1, pages.size)
        assertApproved("markdown", pages.single())
    }

    @Test
    fun aLongTextGoesOnOnTheNextPage() {
        val sentence = "Every line of this paragraph has to be somewhere, at the end of a page as well. "
        val text =
            "First.\n" + sentence.repeat(6) + "\n" + "هذه فقرة طويلة تنتقل إلى الصفحة التالية. ".repeat(14) + "\nLast."
        assertApproved("long-text", draw(text, FileFormat.Txt, height = 280).sideBySide())
    }

    @Test
    fun aLongTableRepeatsItsHeadAndSplitsARowOnlyIfItMust() {
        val rows = (1..9).joinToString("\n") { "$it,Row number $it,short" }
        val long = "10,\"" + "A cell with a very long text in it. ".repeat(60) + "\",end"
        val text = "Number,Text,More\n$rows\n$long\n11,After it,short"
        assertApproved("long-table", draw(text, FileFormat.Csv, height = 320).sideBySide())
    }

    @Test
    fun aTableWithManyColumnsUsesMorePages() {
        val row = (1..24).joinToString(",") { "Column $it" }
        assertApproved("wide-table", draw("$row\n$row", FileFormat.Csv).sideBySide())
    }

    @Test
    fun anEmptyTextIsAnEmptyPage() {
        for (format in listOf(FileFormat.Txt, FileFormat.Markdown, FileFormat.Csv)) {
            assertEquals("$format", 1, draw("", format).size)
        }
    }

    /** Half as large, with a line between the pages. */
    private fun List<Bitmap>.sideBySide(): Bitmap {
        val gap = 6
        val width = first().width / 2 + gap
        val all = Bitmap.createBitmap(size * width, first().height / 2, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(all)
        canvas.drawColor(Color.GRAY)
        forEachIndexed { index, page ->
            val small = Bitmap.createScaledBitmap(page, page.width / 2, page.height / 2, true)
            canvas.drawBitmap(small, (index * width).toFloat(), 0f, null)
        }
        return all
    }

    @Test
    fun table() {
        assertApproved("table", draw(samples.text("table.csv"), FileFormat.Csv).single())
    }
}

/** Pages as pictures, twice as large as in points. */
internal class PictureSheets(override val width: Int, override val height: Int) : Sheets {
    val pages = mutableListOf<Bitmap>()

    override fun start(): Canvas {
        val page = Bitmap.createBitmap(width * 2, height * 2, Bitmap.Config.ARGB_8888)
        page.eraseColor(Color.WHITE)
        pages += page
        return Canvas(page).apply { scale(2f, 2f) }
    }

    override fun finish() = Unit
}

internal fun testFonts(context: Context) = DocumentFonts(
    latin = { context.assets.open("plex_sans_regular.ttf") },
    latinBold = { context.assets.open("plex_sans_semibold.ttf") },
    arabic = { context.assets.open("plex_sans_arabic_regular.ttf") },
    arabicBold = { context.assets.open("plex_sans_arabic_semibold.ttf") }
)
