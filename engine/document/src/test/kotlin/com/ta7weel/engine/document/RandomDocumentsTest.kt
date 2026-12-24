package com.ta7weel.engine.document

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.ta7weel.core.model.FileFormat
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.ConvertRequest
import com.ta7weel.engine.api.DocumentOptions
import com.ta7weel.engine.api.EngineEvent
import com.ta7weel.engine.api.InputRef
import com.ta7weel.engine.api.PagePick
import com.ta7weel.engine.api.Passwords
import com.ta7weel.engine.api.Turn
import com.ta7weel.engine.document.text.CsvReader
import com.ta7weel.engine.document.text.MarkdownReader
import com.ta7weel.engine.document.text.testFonts
import com.ta7weel.testing.DocumentSamples
import com.ta7weel.testing.RandomInputs
import com.ta7weel.testing.RandomTexts
import com.ta7weel.testing.RandomTexts.pick
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Texts, web pages and PDFs that are wrong in ways that chance finds. */
@RunWith(RobolectricTestRunner::class)
class RandomDocumentsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val samples = DocumentSamples(context)

    @Test
    fun everyTextIsRead() {
        val texts = listOf("mixed-1256.txt", "mixed.txt", "notes.md", "page.html", "table.csv").map(samples::bytes)
        val fonts = testFonts(context)
        RandomInputs.tryAll("Texts", usual = 1_000, share = 20) {
            val markdown = MarkdownReader(fonts)
            val check = { random: Random ->
                val bytes = RandomTexts.changed(random.pick(texts), random, 8)
                val text = TextFile.decode(bytes, TextFile.namedInHtml(bytes))
                CsvReader.read(text)
                markdown.read(text)
                val shown = HtmlGuard.withoutHidden(text)
                assertTrue(shown.length <= text.length)
                HtmlGuard.textOf(text)
                val guarded = HtmlGuard.guarded(text, "")
                assertTrue("The rules come first", guarded.indexOf("Content-Security-Policy") in 0..text.length + 100)
            }
            check
        }
    }

    private val ends = ConcurrentHashMap<String, Int>()

    @Test
    fun everyPdfHasAnEnd() {
        PDFBoxResourceLoader.init(context)
        val pdfs = listOf("five-pages.pdf", "three-pages.pdf", "three-pages-modern.pdf", "locked.pdf", "locked-old.pdf")
            .map(samples::bytes)
        RandomInputs.tryAll("PDFs", usual = 200, share = 200) {
            val place = folder.newFolder()
            val passwords = Passwords()
            val key = passwords.keep(DocumentSamples.PASSWORD)
            val converter = DocumentConverter(context.contentResolver, passwords, DeskTools(context))
            val check = { random: Random ->
                val input = File(place, "input").apply {
                    writeBytes(RandomTexts.changed(random.pick(pdfs), random, 10))
                }
                val picks = listOf(PagePick(0, 1, Turn.Right), PagePick(0, 0)).takeIf { random.nextBoolean() }
                val options =
                    DocumentOptions(pages = picks, everyPage = random.nextInt(4) == 0, passwordKeys = listOf(key))
                val target = random.pick(listOf(FileFormat.Pdf, FileFormat.Txt))
                var parts = 0
                val request = ConvertRequest(
                    InputRef(Uri.fromFile(input), FileFormat.Pdf),
                    target,
                    ConversionOptions(document = options),
                    File(place, "output")
                ) { File(place, "part${parts++}") }
                val end = runBlocking { converter.convert(request).last() }
                ends.merge((end as? EngineEvent.Failed)?.code?.name ?: "Converted", 1, Int::plus)
                assertFalse("Something is left", File(place, "output.work").exists())
                place.listFiles().orEmpty().forEach { it.delete() }
            }
            check
        }
        println("How they ended: $ends")
    }
}
