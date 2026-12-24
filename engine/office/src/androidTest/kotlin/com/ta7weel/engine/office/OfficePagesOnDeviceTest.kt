package com.ta7weel.engine.office

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.Process
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.ConvertRequest
import com.ta7weel.engine.api.EngineEvent
import com.ta7weel.engine.api.InputRef
import com.ta7weel.testing.OfficeSamples
import java.io.File
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTimedValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** LibreOffice itself, in its own process. It runs nowhere but on a phone or an emulator. */
@RunWith(AndroidJUnit4::class)
class OfficePagesOnDeviceTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val samples = OfficeSamples(InstrumentationRegistry.getInstrumentation().context)
    private val folder = File(context.cacheDir, "pages")
    private val output = File(folder, "result")
    private val working = File(context.cacheDir, "libreoffice")
    private val converter = OfficeConverter(context)

    @Before
    fun prepare() {
        folder.deleteRecursively()
        folder.mkdirs()
        working.deleteRecursively()
    }

    @After
    fun clean() {
        folder.deleteRecursively()
    }

    private fun CoroutineScope.start(input: File) = async(Dispatchers.IO) {
        val source = InputRef(Uri.fromFile(input), checkNotNull(FileFormat.fromName(input.name)))
        val request =
            ConvertRequest(source, FileFormat.Pdf, ConversionOptions(), output) { error("A PDF is one file") }
        converter.convert(request).last()
    }

    private fun convert(input: File): EngineEvent {
        val (end, time) = measureTimedValue { runBlocking { start(input).await() } }
        Log.i("Ta7weelTiming", "${input.name} to PDF: ${time.inWholeMilliseconds} ms")
        return end
    }

    private fun problem(input: File) = (convert(input) as EngineEvent.Failed).code

    private class Picture(val width: Int, val height: Int, val pixels: IntArray)

    private fun pages(): List<Picture> =
        PdfRenderer(ParcelFileDescriptor.open(output, ParcelFileDescriptor.MODE_READ_ONLY)).use { pdf ->
            List(pdf.pageCount) { index ->
                pdf.openPage(index).use { page ->
                    val picture = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
                    picture.eraseColor(Color.WHITE)
                    page.render(picture, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    val pixels = IntArray(page.width * page.height)
                    picture.getPixels(pixels, 0, page.width, 0, 0, page.width, page.height)
                    Picture(page.width, page.height, pixels)
                }
            }
        }

    /** How much of each page is not white, in thousandths. */
    private fun ink(): List<Int> = pages().map { page ->
        page.pixels.count { it != Color.WHITE } * 1000 / page.pixels.size
    }

    private fun officeProcess() = context.getSystemService(ActivityManager::class.java).runningAppProcesses.orEmpty()
        .find { it.processName == "${context.packageName}:office" }?.pid

    @Test
    fun everySampleBecomesPages() {
        assertTrue("LibreOffice is in the app", isLibreOfficeThere)
        val names = listOf(
            "report.docx",
            "report.odt",
            "slides.pptx",
            "table.xlsx",
            "table.ods",
            "old.doc",
            "old.ppt",
            "old.xls"
        )
        for (name in names) {
            assertEquals(name, EngineEvent.Output(), convert(samples.copyTo(folder, name)))
            val ink = ink()
            assertTrue("$name has pages with something on them: $ink", ink.isNotEmpty() && ink.first() > 1)
            val pdf = output.readBytes().toString(Charsets.ISO_8859_1)
            assertFalse("$name shows a mark for its comment", Regex("/Subtype ?/Text\\b") in pdf)
            assertNull("The process is gone", officeProcess())
        }
    }

    /**
     * The first sheet needs one column and a few rows more than its paper and has a comment that is always shown. The
     * second needs three pages. The third has a chart whose labels are placed from the edge of the chart.
     */
    @Test
    fun aSheetThatOverflowsALittleStaysOnItsPage() {
        assertEquals(EngineEvent.Output(), convert(samples.copyTo(folder, "overflowing.xlsx")))
        val pages = pages()
        assertEquals("Pages: 1 for the first sheet, 3 for the wide one, 1 for the chart", 5, pages.size)
        val yellow = pages.first().pixels.count { Color.blue(it) < 240 && Color.red(it) > 240 && Color.green(it) > 240 }
        assertEquals("Pixels of the comment", 0, yellow)

        // A label outside of the chart makes the chart smaller, because both have to fit into the same place. The frame
        // of the chart is 198 points high, and it is the last thing to the right only when all labels are inside.
        val chart = pages.last()
        fun ink(x: Int) = (0 until chart.height).count { y -> chart.pixels[y * chart.width + x] != Color.WHITE }
        val edge = (chart.width - 1 downTo 0).first { ink(it) > 0 }
        val frame = maxOf(ink(edge), ink(edge - 1))
        assertTrue("The frame at the right edge of the chart is $frame points high", frame in 190..205)
    }

    private val isLibreOfficeThere
        get() = runBlocking { converter.capabilities() }.any { it.target == FileFormat.Pdf }

    private fun word(paragraphs: String, links: String = "") = File(folder, "made.docx").also { file ->
        val main = "http://schemas.openxmlformats.org"
        ZipOutputStream(file.outputStream()).use { zip ->
            fun part(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
            }
            part(
                "[Content_Types].xml",
                """<Types xmlns="$main/package/2006/content-types"><Default Extension="rels" """ +
                    """ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""" +
                    """<Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-""" +
                    """officedocument.wordprocessingml.document.main+xml"/></Types>"""
            )
            part(
                "_rels/.rels",
                """<Relationships xmlns="$main/package/2006/relationships"><Relationship Id="r1" """ +
                    """Type="$main/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>""" +
                    "</Relationships>"
            )
            part(
                "word/_rels/document.xml.rels",
                """<Relationships xmlns="$main/package/2006/relationships">$links</Relationships>"""
            )
            part(
                "word/document.xml",
                """<w:document xmlns:w="$main/wordprocessingml/2006/main" xmlns:v="urn:schemas-microsoft-com:vml" """ +
                    """xmlns:r="$main/officeDocument/2006/relationships"><w:body>$paragraphs</w:body></w:document>"""
            )
        }
    }

    @Test
    fun oldArabicFontsHaveAStandIn() {
        val look = """<w:rPr><w:rFonts w:cs="Traditional Arabic"/><w:rtl/></w:rPr>"""
        val text = "<w:p><w:pPr><w:bidi/></w:pPr><w:r>$look<w:t>تقرير الميناء لشهر يوليو</w:t></w:r></w:p>"
        assertEquals(EngineEvent.Output(), convert(word(text)))
        assertTrue("Scheherazade" in output.readBytes().toString(Charsets.ISO_8859_1))
    }

    @Test
    fun aDocumentCannotCallTheInternetOrOpenOtherFiles() {
        val secret = File(folder, "secret.png")
        Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
            .let { picture -> secret.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        ServerSocket(0).use { server ->
            server.soTimeout = 1
            val type = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/image"
            val targets = listOf("http://127.0.0.1:${server.localPort}/spy.png", Uri.fromFile(secret).toString())
            val links = targets.mapIndexed { index, target ->
                """<Relationship Id="p$index" Type="$type" Target="$target" TargetMode="External"/>"""
            }
            val pictures = targets.indices.joinToString("") {
                """<w:p><w:r><w:pict><v:shape style="width:200pt;height:200pt"><v:imagedata r:id="p$it"/></v:shape>""" +
                    "</w:pict></w:r></w:p>"
            }
            val end = convert(word("$pictures<w:p><w:r><w:t>Hello</w:t></w:r></w:p>", links.joinToString("")))
            assertEquals(EngineEvent.Output(), end)
            val calls = try {
                server.accept().close()
                1
            } catch (_: SocketTimeoutException) {
                0
            }
            assertEquals("Calls to the server", 0, calls)
        }
        val red = PdfRenderer(ParcelFileDescriptor.open(output, ParcelFileDescriptor.MODE_READ_ONLY)).use { pdf ->
            pdf.openPage(0).use { page ->
                val picture = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
                page.render(picture, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                val pixels = IntArray(page.width * page.height)
                picture.getPixels(pixels, 0, page.width, 0, 0, page.width, page.height)
                pixels.count { it == Color.RED }
            }
        }
        assertEquals("Pixels of the other file", 0, red)
    }

    @Test
    fun aLockedOldFileSaysSo() {
        val bytes = samples.bytes("old.doc")
        val start = (0 until bytes.size step 512).first { bytes[it] == 0xEC.toByte() && bytes[it + 1] == 0xA5.toByte() }
        // The marks of a password from the time of Word 97.
        bytes[start + 11] = (bytes[start + 11].toInt() or 0x81).toByte()
        byteArrayOf(0x12, 0x34, 0x56, 0x78).copyInto(bytes, start + 14)
        assertEquals(ErrorCode.PasswordNeeded, problem(File(folder, "locked.doc").apply { writeBytes(bytes) }))
    }

    /** LibreOffice's own process has the document. It makes this folder first, see `LibreOfficeFolder`. */
    private suspend fun waitUntilItWorks() = withTimeout(20.seconds) {
        while (officeProcess() == null || !working.exists()) delay(5)
    }

    @Test
    fun aCrashEndsOnlyTheJob() = runBlocking {
        val job = start(samples.copyTo(folder, "old.ppt"))
        waitUntilItWorks()
        officeProcess()?.let(Process::killProcess)
        val end = withTimeout(30.seconds) { job.await() }
        assertEquals(ErrorCode.Unknown, (end as EngineEvent.Failed).code)
        assertEquals("The next one works", EngineEvent.Output(), start(samples.copyTo(folder, "report.docx")).await())
    }

    @Test
    fun cancellingStopsTheProcess() = runBlocking {
        val job = start(samples.copyTo(folder, "old.ppt"))
        waitUntilItWorks()
        withTimeout(5.seconds) { job.cancelAndJoin() }
        withTimeout(5.seconds) {
            while (officeProcess() != null) delay(20)
        }
        assertFalse(File("${output.path}.work").exists())
        assertEquals("The next one works", EngineEvent.Output(), start(samples.copyTo(folder, "report.docx")).await())
    }
}
