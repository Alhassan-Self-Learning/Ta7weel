package com.ta7weel.engine.office

import android.content.Context
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ta7weel.core.model.FileFormat
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.ConvertRequest
import com.ta7weel.engine.api.EngineEvent
import com.ta7weel.engine.api.InputRef
import com.ta7weel.engine.office.pages.OfficeProcess
import com.ta7weel.testing.OfficeSamples
import com.ta7weel.testing.RandomTexts
import com.ta7weel.testing.RandomTexts.oneIn
import com.ta7weel.testing.RandomTexts.pick
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTimedValue
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Damaged documents for LibreOffice. It may give up or crash, because it has a process of its own. The app may not, and
 * the next document has to work. Unlike `RandomInputs`, one after the other, and a few unless the argument
 * `randomInputs` says more.
 */
@RunWith(AndroidJUnit4::class)
class RandomPagesTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val samples = OfficeSamples(InstrumentationRegistry.getInstrumentation().context)
    private val folder = File(context.cacheDir, "random")
    private val output = File(folder, "result")
    private val converter = OfficeConverter(context.contentResolver, OfficeProcess(context, LONGEST))

    /** The large one, `old.ppt`, would take most of the time. */
    private val names =
        listOf("report.docx", "report.odt", "slides.pptx", "table.xlsx", "table.ods", "old.doc", "old.xls")
    private val contents = names.associateWith(samples::bytes)

    @Before
    fun prepare() {
        folder.deleteRecursively()
        folder.mkdirs()
    }

    @After
    fun clean() {
        folder.deleteRecursively()
    }

    private fun convert(name: String, content: ByteArray): EngineEvent {
        val input = File(folder, name).apply { writeBytes(content) }
        val source = InputRef(Uri.fromFile(input), checkNotNull(FileFormat.fromName(name)))
        val request =
            ConvertRequest(source, FileFormat.Pdf, ConversionOptions(), output) { error("A PDF is one file") }
        return runBlocking { converter.convert(request).last() }
    }

    private fun damaged(name: String, random: Random): ByteArray {
        val content = contents.getValue(name)
        if (name.startsWith("old") || random.oneIn(20)) return RandomTexts.changed(content, random, 12)
        val parts = ZipInputStream(content.inputStream()).use { zip ->
            generateSequence { zip.nextEntry }.map { it.name to zip.readBytes() }.toList()
        }
        val chosen = List(random.nextInt(1, 4)) { random.pick(parts).first }
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            for ((part, whole) in parts) {
                if (part in chosen && random.oneIn(12)) continue
                zip.putNextEntry(ZipEntry(part))
                zip.write(if (part in chosen) RandomTexts.changed(whole, random, 4) else whole)
            }
        }
        return bytes.toByteArray()
    }

    private fun pages() = PdfRenderer(ParcelFileDescriptor.open(output, ParcelFileDescriptor.MODE_READ_ONLY))
        .use { it.pageCount }

    @Test
    fun aDamagedFileHarmsNobody() {
        val count = InstrumentationRegistry.getArguments().getString("randomInputs")?.toInt() ?: USUAL
        val ends = sortedMapOf<String, Int>()
        var slowest = Duration.ZERO
        repeat(count) { number ->
            val random = Random(number)
            val name = random.pick(names)
            val (end, time) = measureTimedValue { convert(name, damaged(name, random)) }
            val word = if (end is EngineEvent.Failed) end.code.name else "Converted"
            if (word == "Converted") assertTrue("Number $number, $name, has no pages", pages() > 0)
            assertTrue("Number $number, $name, took $time", time < LONGEST + 10.seconds)
            if (word in rare) Log.i(TAG, "Number $number, $name: $word after $time")
            ends.merge(word, 1, Int::plus)
            slowest = maxOf(slowest, time)
        }
        Log.i(TAG, "Damaged files: $count, and they ended as $ends. The slowest took $slowest.")
        assertTrue("Most files have to get to LibreOffice: $ends", ends.getOrDefault("Converted", 0) > count / 4)
        assertEquals(EngineEvent.Output(), convert("report.docx", contents.getValue("report.docx")))
    }

    private companion object {
        const val USUAL = 40
        const val TAG = "OfficePages"
        val LONGEST = 60.seconds

        /** A crash, and too much work or memory. */
        val rare = setOf("Unknown", "TooLarge")
    }
}
