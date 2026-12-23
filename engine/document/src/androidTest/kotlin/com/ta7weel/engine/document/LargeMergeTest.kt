package com.ta7weel.engine.document

import android.graphics.Bitmap
import android.os.Debug
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.model.FileFormat
import com.ta7weel.engine.api.EngineEvent
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Random
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Three PDFs of 100 pages, each page with a photo of its own, like three scanned books. */
@RunWith(AndroidJUnit4::class)
class LargeMergeTest {
    @get:Rule
    val phone = OnDevice()

    /** Noise, because an even picture would take no space. */
    private fun photo(seed: Long): ByteArray {
        val random = Random(seed)
        val small = Bitmap.createBitmap(IntArray(300 * 400) { random.nextInt() or OPAQUE }, 300, 400, CONFIG)
        val large = Bitmap.createScaledBitmap(small, 900, 1200, true)
        return ByteArrayOutputStream().also { large.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
    }

    private fun book(name: String, photos: List<ByteArray>): File {
        val file = File(phone.folder, "$name.pdf")
        PDDocument(MemoryUsageSetting.setupTempFileOnly().setTempDir(phone.folder)).use { document ->
            repeat(PAGES) { number ->
                val page = PDPage(PDRectangle.A4).also(document::addPage)
                val picture = JPEGFactory.createFromStream(
                    document,
                    ByteArrayInputStream(photos[number % photos.size])
                )
                PDPageContentStream(document, page).use {
                    it.drawImage(picture, 40f, 100f, 515f, 687f)
                    it.beginText()
                    it.setFont(PDType1Font.HELVETICA, 14f)
                    it.newLineAtOffset(40f, 60f)
                    it.showText("$name page $number.")
                    it.endText()
                }
            }
            document.save(file)
        }
        return file
    }

    private fun memory() = Debug.MemoryInfo().also(Debug::getMemoryInfo).totalPss / 1024

    @Test
    fun threeHundredPagesStayUnder256Megabytes() = runBlocking {
        val names = listOf("First", "Second", "Third")
        val photos = List(10) { photo(it.toLong()) }
        val books = names.map { book(it, photos) }
        Runtime.getRuntime().gc()

        val before = memory()
        val most = AtomicInteger(before)
        val done = AtomicBoolean(false)
        val watcher = thread {
            while (!done.get()) {
                most.set(maxOf(most.get(), memory()))
                Thread.sleep(50)
            }
        }
        val started = System.nanoTime()
        val end = try {
            phone.convert(books, FileFormat.Pdf)
        } finally {
            done.set(true)
            watcher.join()
        }
        val seconds = (System.nanoTime() - started) / 1_000_000_000.0
        val report = "Merging 3 x $PAGES pages, ${books.sumOf { it.length() } / 1_000_000} MB: " +
            "$before MB of memory before, ${most.get()} MB at most, $seconds s"
        Log.i("Ta7weelTiming", report)
        assertEquals(EngineEvent.Output(), end)
        assertTrue(report, most.get() < 256)

        val order = Regex("(\\w+) page (\\d+)\\.").findAll(phone.words(phone.result)).map { it.value }.toList()
        assertEquals(names.flatMap { name -> List(PAGES) { "$name page $it." } }, order)
        PageRenderer(phone.result).use { pages ->
            assertEquals(3 * PAGES, pages.pages)
            // The photos came along as well.
            val page = pages.draw(3 * PAGES - 1) { width, _ -> 200f / width }
            assertTrue(page.getPixel(100, 130) != page.getPixel(5, 5))
        }
    }

    private companion object {
        const val PAGES = 100
        const val OPAQUE = 0xFF shl 24
        val CONFIG = Bitmap.Config.ARGB_8888
    }
}
