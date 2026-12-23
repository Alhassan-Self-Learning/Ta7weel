package com.ta7weel.engine.office

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.engine.api.EngineEvent
import com.ta7weel.engine.office.MadeFiles.Companion.words
import com.ta7weel.engine.office.pages.OfficeProcess
import com.ta7weel.engine.office.pages.PageMaker
import com.ta7weel.testing.OfficeSamples
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What happens before and after LibreOffice, which itself only runs on a phone. See OfficePagesOnDeviceTest. */
@RunWith(RobolectricTestRunner::class)
class PagesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val samples = OfficeSamples(context)
    private val oldStart = intArrayOf(0xD0, 0xCF, 0x11, 0xE0, 0xA1, 0xB1, 0x1A, 0xE1).map { it.toByte() }.toByteArray()

    private val maker = object : PageMaker {
        override val isAvailable = true
        var problem: ErrorCode? = null
        val seen = mutableListOf<String>()

        override suspend fun makePdf(input: File, output: File) {
            seen += input.name
            // LibreOffice looks into the file, and puts one beside it.
            assertTrue(input.length() > 0 && File(input.parentFile, ".~lock").createNewFile())
            problem?.let { throw FileProblem(it, "No") }
            output.writeText("%PDF-pages")
        }
    }
    private val files = MadeFiles(folder, maker)

    private fun capabilities(pages: PageMaker) =
        runBlocking { OfficeConverter(context.contentResolver, pages).capabilities() }

    @Test
    fun onlyAPhoneWithLibreOfficeOffersPdf() {
        assertFalse(OfficeProcess(context).isAvailable)
        assertTrue(capabilities(NoPages).none { it.target == FileFormat.Pdf })
        assertEquals(FileFormat.office, capabilities(maker).single { it.target == FileFormat.Pdf }.sources)
    }

    @Test
    fun newAndOldFilesBecomePdf() {
        val old = folder.newFile().apply { writeBytes(oldStart + ByteArray(2000)) }
        val made = listOf(
            samples.copyTo(folder.root, "report.docx") to FileFormat.Docx,
            samples.copyTo(folder.root, "table.ods") to FileFormat.Ods,
            old to FileFormat.Xls
        ).map { (file, format) ->
            val before = file.readBytes()
            val request = files.request(file, format, FileFormat.Pdf)
            assertEquals(EngineEvent.Output(), files.end(request))
            assertArrayEquals("The document stays as it is", before, file.readBytes())
            assertFalse("Nothing is left behind", File("${request.output.path}.work").exists())
            request.output.readText()
        }
        assertEquals(List(3) { "%PDF-pages" }, made)
        assertEquals(listOf("document.docx", "document.ods", "document.xls"), maker.seen)
    }

    @Test
    fun filesThatCannotWorkNeverReachLibreOffice() {
        fun problem(file: File, from: FileFormat) = files.problem(file, from, FileFormat.Pdf)
        assertEquals(
            ErrorCode.PasswordNeeded,
            problem(samples.copyTo(folder.root, "locked.docx"), FileFormat.Docx)
        )
        val old = folder.newFile().apply { writeBytes(oldStart + ByteArray(2000)) }
        assertEquals("An old file with a new name", ErrorCode.UnsupportedFormat, problem(old, FileFormat.Docx))
        assertEquals("No Office file", ErrorCode.DamagedFile, problem(folder.newFile(), FileFormat.Doc))
        val bomb = folder.newFile()
        ZipOutputStream(bomb.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("word/document.xml"))
            repeat(60) { zip.write(ByteArray(1024 * 1024)) }
        }
        assertEquals("A bomb", ErrorCode.TooLarge, problem(bomb, FileFormat.Docx))
        val entity = files.word(
            words("Hello"),
            "word/theme/broken.xml" to "This is no XML",
            "word/footer1.xml" to "<!DOCTYPE x [<!ENTITY file SYSTEM \"file:///secret\">]><footer>&file;</footer>"
        )
        assertEquals("An entity", ErrorCode.DamagedFile, problem(entity, FileFormat.Docx))
        assertEquals(emptyList<String>(), maker.seen)
    }

    @Test
    fun whatLibreOfficeCannotDoFailsTheJob() {
        for (code in listOf(ErrorCode.DamagedFile, ErrorCode.PasswordNeeded, ErrorCode.Unknown)) {
            maker.problem = code
            assertEquals(code, files.problem(files.word(words("Hello")), to = FileFormat.Pdf))
        }
    }

    @Test(timeout = 20_000)
    fun cancellingStopsLibreOffice() = runBlocking {
        val began = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        val slow = object : PageMaker {
            override val isAvailable = true

            override suspend fun makePdf(input: File, output: File) = try {
                began.complete(Unit)
                awaitCancellation()
            } finally {
                stopped.complete(Unit)
            }
        }
        val request = files.request(files.word(words("Hello")), FileFormat.Docx, FileFormat.Pdf)
        val converter = OfficeConverter(context.contentResolver, slow)
        val job = launch(Dispatchers.IO) { converter.convert(request).collect {} }
        began.await()
        val mark = TimeSource.Monotonic.markNow()
        job.cancelAndJoin()
        assertTrue(stopped.isCompleted && mark.elapsedNow() < 2.seconds)
        assertFalse(File("${request.output.path}.work").exists())
    }
}
