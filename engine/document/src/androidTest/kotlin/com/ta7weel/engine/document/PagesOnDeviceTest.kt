package com.ta7weel.engine.document

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.engine.api.DocumentOptions
import com.ta7weel.engine.api.EngineEvent
import com.ta7weel.engine.api.InputRef
import com.ta7weel.engine.api.PageDetail
import com.ta7weel.engine.api.PageMargin
import com.ta7weel.engine.api.PagePick
import com.ta7weel.engine.api.PagesResult
import com.ta7weel.engine.api.Paper
import com.ta7weel.engine.api.Turn
import com.ta7weel.testing.DocumentSamples
import com.ta7weel.testing.assertLooksLike
import com.ta7weel.testing.assertSameInk
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** What only a phone can prove: writing and opening PDFs with Android's own classes. */
@RunWith(AndroidJUnit4::class)
class PagesOnDeviceTest {
    @get:Rule
    val phone = OnDevice()

    private fun assertColor(what: String, expected: Int, found: Int) {
        val apart = listOf<(Int) -> Int>(Color::red, Color::green, Color::blue).maxOf {
            abs(it(expected) - it(found))
        }
        assertTrue("$what is ${Integer.toHexString(found)}", apart <= 12)
    }

    /** The approved picture was looked at letter by letter. This is the same text as a PDF of this phone. */
    @Test
    fun aMixedTextHasJoinedLettersInTheRightOrder() = runBlocking {
        assertEquals(EngineEvent.Output(), phone.convert(listOf(phone.document("mixed.txt")), FileFormat.Pdf))
        val page = PageRenderer(phone.result).use {
            assertEquals(1, it.pages)
            it.draw(0) { _, _ -> 2f }
        }
        assertSameInk(phone.approvedPage("mixed-text.png"), page, "The PDF", within = 2, share = 0.9)

        // And back again. An Arabic reader must not find the letters of a word in another order.
        val pdf = File(phone.folder, "mixed.pdf").apply { writeBytes(phone.result.readBytes()) }
        assertEquals(EngineEvent.Output(), phone.convert(listOf(pdf), FileFormat.Txt))
        val lines = phone.result.readLines().map { it.trim() }.filter { it.isNotEmpty() }
        // The telephone number stands between English and Arabic, and can belong to either.
        // Android does not name every sign above a letter in its PDFs, so those are not compared.
        val expected = phone.documents.text("mixed.txt").lines().filter { it.isNotEmpty() && "+968" !in it }
        val found = lines.filter { "968+" !in it && "+968" !in it }
        assertEquals(expected.map(::withoutMarks), found.map(::withoutMarks))
    }

    private fun withoutMarks(line: String) = line.filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }

    @Test
    fun aLongTextLosesNoLine() = runBlocking {
        val lines = List(6_000) { "Line number $it of a long text" }
        val file = File(phone.folder, "long.txt").apply { writeText(lines.joinToString("\n")) }
        assertEquals(EngineEvent.Output(), phone.convert(listOf(file), FileFormat.Pdf))
        val found = phone.words(phone.result).lines().map { it.trim() }.filter { it.isNotEmpty() }
        assertEquals(lines.size, found.size)
        assertEquals(lines, found)
        assertTrue(PageRenderer(phone.result).use { it.pages } > 100)
    }

    @Test
    fun markdownAndTablesBecomePages() = runBlocking {
        for ((name, approved) in listOf("notes.md" to "markdown.png", "table.csv" to "table.png")) {
            assertEquals(name, EngineEvent.Output(), phone.convert(listOf(phone.document(name)), FileFormat.Pdf))
            val page = PageRenderer(phone.result).use { it.draw(0) { _, _ -> 2f } }
            // Code uses the phone's own letters, which are higher on some phones and move what is below.
            val height = if (approved == "markdown.png") 790 else page.height
            val expected = phone.approvedPage(approved)
            assertSameInk(expected.top(height), page.top(height), name, within = 2, share = 0.9)
        }
    }

    private fun Bitmap.top(rows: Int) = Bitmap.createBitmap(this, 0, 0, width, rows)

    @Test
    fun pagesBecomePicturesOfTheChosenSize() = runBlocking {
        val pdf = phone.document("three-pages.pdf")
        val picks = listOf(PagePick(0, 2), PagePick(0, 0, Turn.Right))
        val sizes = mapOf(
            PageDetail.Screen to (793 to 1123),
            PageDetail.Standard to (1240 to 1754),
            PageDetail.Print to (2479 to 3508)
        )
        for ((detail, size) in sizes) {
            for (target in listOf(FileFormat.Jpeg, FileFormat.Png)) {
                val end = phone.convert(listOf(pdf), target, DocumentOptions(detail = detail, pages = picks))
                val (third, first) = (end as EngineEvent.Output).parts
                val upright = decode(third)
                // Android gives the size of a page in whole points.
                val point = detail.dotsPerInch / 72.0 + 1
                assertTrue("$size ${upright.width}", abs(size.first - upright.width) <= point)
                assertTrue("$size ${upright.height}", abs(size.second - upright.height) <= point)
                // The wide bar at the top has the colour of its page.
                assertColor("Page 3", 0xFF1E8449.toInt(), upright.at(0.5, 0.13))
                assertColor("The foot of page 3", 0xFF202020.toInt(), upright.at(0.11, 0.917))
                val turned = decode(first)
                assertTrue(turned.width > turned.height)
                assertColor("Page 1", 0xFFC0392B.toInt(), turned.at(0.87, 0.5))
                assertColor("The foot of page 1", 0xFF202020.toInt(), turned.at(0.083, 0.11))
            }
        }
    }

    private fun decode(file: File): Bitmap = checkNotNull(BitmapFactory.decodeFile(file.path))

    private fun Bitmap.at(x: Double, y: Double) = getPixel((width * x).toInt(), (height * y).toInt())

    @Test
    fun aLockedPdfNeedsItsPassword() = runBlocking {
        for (name in listOf("locked.pdf", "locked-old.pdf")) {
            val pdf = phone.document(name)
            for (target in listOf(FileFormat.Pdf, FileFormat.Jpeg, FileFormat.Txt)) {
                val closed = phone.convert(listOf(pdf), target) as EngineEvent.Failed
                assertEquals("$name to $target", ErrorCode.PasswordNeeded, closed.code)
                val key = phone.passwords.keep(DocumentSamples.PASSWORD)
                val open = phone.convert(listOf(pdf), target, DocumentOptions(passwordKeys = listOf(key)))
                val parts = (open as EngineEvent.Output).parts
                if (target == FileFormat.Jpeg) assertEquals(3, parts.size)
                if (target == FileFormat.Pdf) assertEquals(3, PageRenderer(phone.result).use { it.pages })
                if (target == FileFormat.Txt) assertTrue("banana" in phone.result.readText())
            }
        }
    }

    @Test
    fun everyProblemHasItsOwnName() = runBlocking {
        suspend fun problem(name: String, target: FileFormat) =
            (phone.convert(listOf(phone.document(name)), target) as EngineEvent.Failed).code
        for (target in listOf(FileFormat.Pdf, FileFormat.Png, FileFormat.Txt)) {
            assertEquals("$target", ErrorCode.DamagedFile, problem("cut-off.pdf", target))
            assertEquals("$target", ErrorCode.DamagedFile, problem("not-a-pdf.pdf", target))
            assertEquals("$target", ErrorCode.NotAllowed, problem("restricted.pdf", target))
        }
        assertEquals(ErrorCode.NoText, problem("scanned.pdf", FileFormat.Txt))
        assertTrue("An empty file", !phone.result.exists() || phone.result.length() == 0L)
    }

    @Test
    fun photosBecomePages() = runBlocking {
        val photos = listOf("photo.jpg", "turned-6.jpg").map { phone.pictures.copyTo(phone.folder, it) }
        val options = DocumentOptions(paper = Paper.Picture, margin = PageMargin.None)
        assertEquals(EngineEvent.Output(), phone.convert(photos, FileFormat.Pdf, options))
        PageRenderer(phone.result).use { pages ->
            assertEquals(2, pages.pages)
            repeat(2) {
                val page = pages.draw(it) { width, _ -> 640f / width }
                assertLooksLike(phone.pictures.reference(), page, "Page $it", likeness = 0.9)
            }
        }
    }

    @Test
    fun thePagesCanBeLookedAtAndNothingStays() = runBlocking {
        val viewer = PhonePageViewer(phone.context)
        val cache = File(phone.context.cacheDir, "pages")
        suspend fun open(name: String, password: String? = null) =
            viewer.open(InputRef(Uri.fromFile(phone.document(name)), FileFormat.Pdf), password)

        assertEquals(PagesResult.Locked(wrong = false), open("locked.pdf"))
        assertEquals(PagesResult.Locked(wrong = true), open("locked.pdf", "something else"))
        assertEquals(PagesResult.Failed(ErrorCode.DamagedFile), open("cut-off.pdf"))
        assertEquals(PagesResult.Failed(ErrorCode.DamagedFile), open("not-a-pdf.pdf"))
        val files = listOf(
            open("five-pages.pdf") to 5,
            open("locked.pdf", DocumentSamples.PASSWORD) to 3,
            open("restricted.pdf") to 3
        )
        for ((opened, pages) in files) {
            val file = (opened as PagesResult.Open).file
            assertEquals(pages, file.pages)
            assertEquals("Page 1 of $pages", pages != 3 || opened !== files.last().first, file.mayChange)
            val picture = checkNotNull(file.picture(1, 200))
            assertEquals(200, picture.width)
            assertColor("Page 2", 0xFF2471A3.toInt(), picture.at(0.5, 0.13))
            assertNotNull(file.picture(0, 50))
            file.close()
            assertNull(file.picture(0, 50))
        }
        assertEquals("Left behind", emptyList<String>(), cache.list().orEmpty().toList())
    }
}
