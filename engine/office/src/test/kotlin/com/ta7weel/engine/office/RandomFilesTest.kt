package com.ta7weel.engine.office

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.ConvertRequest
import com.ta7weel.engine.api.EngineEvent
import com.ta7weel.engine.api.InputRef
import com.ta7weel.engine.office.pages.PageMaker
import com.ta7weel.testing.OfficeSamples
import com.ta7weel.testing.RandomInputs
import com.ta7weel.testing.RandomTexts
import com.ta7weel.testing.RandomTexts.oneIn
import com.ta7weel.testing.RandomTexts.pick
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.random.Random
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Office files that are wrong in every way that chance can find. Each ends as a result or as a named problem. */
@RunWith(RobolectricTestRunner::class)
class RandomFilesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()

    private class Sample(val from: FileFormat, val to: List<FileFormat>, val parts: Map<String, ShuffledXml>)

    /** Only the parts that a reader asks for. The others would take most of the time. */
    private val read = Regex(
        "(.*/)?(_rels/.*\\.rels|document|styles|numbering|footnotes|endnotes|content|manifest|presentation|workbook|" +
            "sharedStrings|sheet\\d+|slide\\d+|data\\d+)(\\.xml)?"
    )

    private fun sample(name: String, from: FileFormat, vararg to: FileFormat): Sample {
        val parts = ZipFile(OfficeSamples(context).copyTo(folder.root, name)).use { zip ->
            zip.entries().toList().filter { read.matches(it.name) }.associate {
                it.name to ShuffledXml(zip.getInputStream(it).use { part -> part.readBytes() }.decodeToString())
            }
        }
        assertTrue("$name: ${parts.keys}", parts.size > 1)
        return Sample(from, to.toList(), parts)
    }

    private val samples by lazy {
        listOf(
            sample("report.docx", FileFormat.Docx, FileFormat.Html, FileFormat.Txt, FileFormat.Pdf),
            sample("report.odt", FileFormat.Odt, FileFormat.Html, FileFormat.Txt, FileFormat.Pdf),
            sample("slides.pptx", FileFormat.Pptx, FileFormat.Html, FileFormat.Txt, FileFormat.Pdf),
            sample("table.xlsx", FileFormat.Xlsx, FileFormat.Csv, FileFormat.Pdf),
            sample("formulas.xlsx", FileFormat.Xlsx, FileFormat.Csv, FileFormat.Pdf),
            sample("table.ods", FileFormat.Ods, FileFormat.Csv, FileFormat.Pdf)
        )
    }

    private fun file(sample: Sample, random: Random): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            zip.setLevel(0)
            for ((name, xml) in sample.parts) {
                if (random.oneIn(60)) continue
                zip.putNextEntry(ZipEntry(name))
                val isMain = "rels" !in name && "manifest" !in name
                zip.write(xml.run { if (random.oneIn(if (isMain) 2 else 8)) write(random) else whole }.toByteArray())
            }
        }
        // Now and then the archive itself is damaged.
        return bytes.toByteArray().let { if (random.oneIn(10)) RandomTexts.changed(it, random, 6) else it }
    }

    /** LibreOffice stands behind the checks for a PDF. RandomPagesTest tries it on a device. */
    private object Copy : PageMaker {
        override val isAvailable = true

        override suspend fun makePdf(input: File, output: File) {
            input.copyTo(output)
        }
    }

    private val ends = ConcurrentHashMap<String, Int>()

    private inner class Worker(private val place: File) {
        private val converter = OfficeConverter(context.contentResolver, Copy)
        private val input = File(place, "input")
        private var sheets = 0

        fun convert(random: Random) {
            val sample = random.pick(samples)
            val target = random.pick(sample.to)
            input.writeBytes(file(sample, random))
            val output = File(place, "output")
            val request = ConvertRequest(
                InputRef(Uri.fromFile(input), sample.from),
                target,
                ConversionOptions(),
                output
            ) { File(place, "sheet${sheets++}") }
            val end = runBlocking { converter.convert(request).last() }
            // Unknown is what an error in the code would be called.
            val code = (end as? EngineEvent.Failed)?.code
            ends.merge(code?.name ?: "Converted", 1, Int::plus)
            assertNotEquals("${sample.from} to $target: $end", ErrorCode.Unknown, code)
            if (target == FileFormat.Html && code == null) {
                val page = output.readText()
                assertFalse("A script got into the page", "<script" in page || "=\"javascript:" in page)
            }
            place.listFiles().orEmpty().forEach { it.deleteRecursively() }
            sheets = 0
        }
    }

    @Test
    fun everyFileHasAnEnd() {
        assertTrue(samples.isNotEmpty())
        RandomInputs.tryAll("Office files", usual = 1_500) { Worker(folder.newFolder())::convert }
        println("How they ended: $ends")
        assertTrue(
            "Most files have to get past the archive and the XML",
            ends.getValue("Converted") > ends.values.sum() / 3
        )
    }
}
