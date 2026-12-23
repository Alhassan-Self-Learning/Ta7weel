package com.ta7weel.engine.document

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.engine.api.PagePick
import com.ta7weel.engine.api.Turn
import com.ta7weel.engine.document.PdfFiles.Companion.mayChange
import com.ta7weel.engine.document.PdfFiles.Companion.mayCopy
import com.ta7weel.engine.document.text.ReadingOrder
import com.ta7weel.testing.DocumentSamples
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import java.util.concurrent.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PdfTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val samples = DocumentSamples(context)
    private var checks = 0
    private var stopAt = Int.MAX_VALUE
    private val checkStop = { if (++checks > stopAt) throw CancellationException() }
    private val files by lazy { PdfFiles(folder.newFolder("work"), checkStop) }
    private val arranger by lazy { PageArranger(files, checkStop) }
    private val output by lazy { File(folder.root, "output.pdf") }

    @Before
    fun prepare() = PDFBoxResourceLoader.init(context)

    private fun sample(name: String, password: String? = null) = LocalPdf(samples.copyTo(folder.root, name), password)

    /** The word of each page, and how the page is turned. */
    private fun pagesOf(file: File): List<String> = PDDocument.load(file).use { document ->
        List(document.numberOfPages) { index ->
            val stripper = PDFTextStripper().apply {
                startPage = index + 1
                endPage = index + 1
            }
            val turn = document.getPage(index).rotation
            document.getPage(index).rotation = 0
            val text = stripper.getText(document)
            val word = checkNotNull(DocumentSamples.WORDS.singleOrNull { "the word $it" in text }) { text }
            if (turn == 0) word else "$word/$turn"
        }
    }

    private fun codeOf(work: () -> Unit) = assertThrows(FileProblem::class.java) { work() }.code

    @Test
    fun severalFilesBecomeOne() {
        val sources = listOf(sample("three-pages.pdf"), sample("five-pages.pdf"), sample("three-pages-modern.pdf"))
        assertEquals(11, arranger.join(sources, null, output))
        val three = listOf("apple", "banana", "cherry")
        assertEquals(three + DocumentSamples.WORDS + three, pagesOf(output))
        PDDocument.load(output).use { document ->
            assertEquals(5, document.documentCatalog.documentOutline.children().count())
            assertEquals("filled 4", document.documentCatalog.acroForm.getField("field-date").valueAsString)
        }
    }

    @Test
    fun pagesOfSeveralFilesAreChosenTurnedAndMixed() {
        val pages = listOf(PagePick(1, 4), PagePick(0, 2, Turn.Right), PagePick(1, 0, Turn.Half), PagePick(0, 0))
        val sources = listOf(sample("three-pages.pdf"), sample("five-pages.pdf"))
        assertEquals(4, arranger.join(sources, pages, output))
        assertEquals(listOf("elder", "cherry/90", "apple/180", "apple"), pagesOf(output))
    }

    @Test
    fun aTurnIsAddedToTheOneThePageHas() {
        val turned = File(folder.root, "turned.pdf")
        arranger.join(listOf(sample("three-pages.pdf")), List(3) { PagePick(0, it, Turn.Left) }, turned)
        assertEquals(listOf("apple/270", "banana/270", "cherry/270"), pagesOf(turned))
        arranger.join(listOf(LocalPdf(turned)), listOf(PagePick(0, 1, Turn.Half), PagePick(0, 0, Turn.Right)), output)
        assertEquals(listOf("banana/90", "apple"), pagesOf(output))
    }

    @Test
    fun nothingOfARemovedPageStaysInTheFile() {
        val pages = listOf(PagePick(0, 3), PagePick(0, 0))
        arranger.join(listOf(sample("five-pages.pdf")), pages, output)
        assertEquals(listOf("date", "apple"), pagesOf(output))
        assertGone(output, setOf("apple", "date"))
        PDDocument.load(output).use { document ->
            val titles = document.documentCatalog.documentOutline.children().map { it.title }
            assertEquals(listOf("Chapter apple", "Chapter date"), titles)
            val targets = document.documentCatalog.documentOutline.children().map { it.findDestinationPage(document) }
            assertEquals(listOf(1, 0), targets.map { document.pages.indexOf(it) })
            assertEquals(
                listOf("field-apple", "field-date"),
                document.documentCatalog.acroForm.fieldTree.map {
                    it.fullyQualifiedName
                }
            )
        }
    }

    /** Looks into every object of the file, whether a page shows it or not. */
    private fun assertGone(file: File, kept: Set<String>) {
        PDDocument.load(file).use { document ->
            val all = document.document.objects.mapNotNull { it.`object` }.joinToString("\n") { value ->
                val stream = value as? com.tom_roush.pdfbox.cos.COSStream
                value.toString() + (stream?.createInputStream()?.use { it.readBytes().decodeToString() }.orEmpty())
            }
            for (word in DocumentSamples.WORDS) {
                assertEquals(word, word in kept, "word $word" in all || "field-$word" in all || "Chapter $word" in all)
            }
        }
    }

    @Test
    fun everyPartOfASplitFileHoldsOnlyItsOwnPages() {
        val parts = listOf(listOf(PagePick(0, 4), PagePick(0, 0, Turn.Right)), listOf(PagePick(0, 1)))
        var next = 0
        val results = arranger.split(sample("five-pages.pdf"), parts, {
            File(folder.root, "part${next++}")
        }) { _, _ -> }
        assertEquals(listOf(listOf("elder", "apple/90"), listOf("banana")), results.map(::pagesOf))
        assertGone(results[0], setOf("elder", "apple"))
        assertGone(results[1], setOf("banana"))
        PDDocument.load(results[0]).use { document ->
            // The first page links to the last one, which comes first here, and to a web page.
            val links = document.getPage(1).annotations.filterIsInstance<PDAnnotationLink>()
            assertEquals(2, links.size)
            val target = links.mapNotNull {
                it.destination
            }.single() as com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination
            assertEquals(document.getPage(0), PDPage(target.page.cosObject))
        }
    }

    @Test
    fun aLockedFileSaysSoAndItsPasswordOpensIt() {
        for (name in listOf("locked.pdf", "locked-old.pdf")) {
            assertTrue(name, PdfFiles.mayBeProtected(sample(name).file))
            assertEquals(name, ErrorCode.PasswordNeeded, codeOf { files.open(sample(name)).close() })
            assertEquals(name, ErrorCode.PasswordNeeded, codeOf { files.open(sample(name, "wrong")).close() })
            for (password in listOf(DocumentSamples.PASSWORD, DocumentSamples.OWNER_PASSWORD)) {
                assertEquals(3, arranger.join(listOf(sample(name, password)), null, output))
                // The result opens without a password, as the notice on the screen says.
                assertEquals(listOf("apple", "banana", "cherry"), pagesOf(output))
                assertFalse(PdfFiles.mayBeProtected(output))
            }
        }
        assertFalse(PdfFiles.mayBeProtected(sample("three-pages.pdf").file))
    }

    /** Companies do this. The library for it is left out of the app, so nothing may ask for it either. */
    @Test
    fun aFileLockedWithACertificateIsNotCalledDamaged() {
        val file = sample("locked-old.pdf").file
        val text = file.readText(Charsets.ISO_8859_1)
        assertTrue("/Filter /Standard" in text)
        file.writeText(text.replace("/Filter /Standard", "/Filter /Adobe.PubSec"), Charsets.ISO_8859_1)
        assertEquals(ErrorCode.UnsupportedFormat, codeOf { files.open(LocalPdf(file, "any")).close() })
    }

    @Test
    fun whatTheAuthorForbidsIsNotDone() {
        val restricted = sample("restricted.pdf")
        files.open(restricted).use {
            assertFalse(it.currentAccessPermission.mayChange)
            assertFalse(it.currentAccessPermission.mayCopy)
        }
        assertEquals(ErrorCode.NotAllowed, codeOf { arranger.join(listOf(restricted), null, output) })
        assertEquals(ErrorCode.NotAllowed, codeOf { text(restricted) })
        val opened = sample("restricted.pdf", DocumentSamples.OWNER_PASSWORD)
        assertEquals(3, arranger.join(listOf(opened), null, output))
    }

    @Test
    fun damagedFilesSaySo() {
        for (name in listOf("cut-off.pdf", "not-a-pdf.pdf")) {
            assertEquals(name, ErrorCode.DamagedFile, codeOf { files.open(sample(name)).close() })
        }
        val empty = File(folder.root, "empty.pdf").apply { writeBytes(ByteArray(0)) }
        assertEquals(ErrorCode.DamagedFile, codeOf { files.open(LocalPdf(empty)).close() })
        val whole = samples.bytes("five-pages.pdf")
        for (share in 1..9) {
            val part = File(folder.root, "part.pdf").apply { writeBytes(whole.copyOf(whole.size * share / 10)) }
            assertEquals("$share of 10", ErrorCode.DamagedFile, codeOf { files.open(LocalPdf(part)).close() })
        }
    }

    @Test
    fun aFileWithABrokenMiddleNeverPassesWithoutAWord() {
        val whole = samples.bytes("three-pages.pdf")
        // Every page has its own content, so a hole takes something away wherever it is.
        for (start in 200 until whole.size - 600 step 97) {
            val bytes = whole.copyOf().apply { fill(0x20, start, start + 60) }
            val file = LocalPdf(File(folder.root, "hole.pdf").apply { writeBytes(bytes) })
            try {
                assertEquals(3, arranger.join(listOf(file), null, output))
            } catch (e: FileProblem) {
                assertEquals("A hole at $start", ErrorCode.DamagedFile, e.code)
            }
        }
    }

    private fun text(source: LocalPdf, pages: List<PagePick>? = null): String {
        val target = File(folder.root, "text.txt")
        PdfText(files, checkStop).write(source, pages, target) { _, _ -> }
        return target.readText()
    }

    @Test
    fun textIsTakenFromTheChosenPages() {
        val all = text(sample("three-pages.pdf"))
        assertTrue(all, all.indexOf("apple") in 0 until all.indexOf("cherry"))
        val some = text(sample("three-pages.pdf"), listOf(PagePick(0, 2), PagePick(0, 1)))
        assertEquals("Page 3\nOnly page 3 has the word cherry.\n\nPage 2\nOnly page 2 has the word banana.\n", some)
    }

    @Test
    fun textOfATurnedPageStaysInWords() {
        val turned = File(folder.root, "turned.pdf")
        arranger.join(listOf(sample("three-pages.pdf")), List(3) { PagePick(0, it, Turn.entries[it + 1]) }, turned)
        assertEquals(text(sample("three-pages.pdf")), text(LocalPdf(turned)))

        // The other way to make a page that lies: everything on it is written upwards.
        val lying = File(folder.root, "lying.pdf")
        PDDocument().use { document ->
            val page = PDPage().apply { rotation = 90 }
            document.addPage(page)
            PDPageContentStream(document, page).use {
                it.beginText()
                it.setFont(PDType1Font.HELVETICA, 12f)
                it.setTextMatrix(Matrix(0f, 1f, -1f, 0f, 100f, 100f))
                it.showText("First line of a table")
                it.newLineAtOffset(0f, -20f)
                it.showText("Second line")
                it.endText()
            }
            document.save(lying)
        }
        assertEquals("First line of a table\nSecond line\n", text(LocalPdf(lying)))
    }

    private fun isArabic(part: String) = ReadingOrder.isFromTheRight(part) || part == "%)."

    private fun wordsOf(part: String) = if (isArabic(part)) part.split(Regex("(?<= )")) else listOf(part)

    private fun mirrored(part: String) = part.reversed().map {
        when (it) {
            '(' -> ')'
            ')' -> '('
            else -> it
        }
    }.joinToString("")

    /** The first word is on the right, and the next one is drawn to the left of it. That is what Android does. */
    @Test
    fun aMixedLineIsReadInItsOrderHoweverItWasDrawn() {
        val file = File(folder.root, "mixed.pdf")
        val lines = listOf(
            listOf("اسم التطبيق ", "Ta7weel", " ويعمل على ", "Android 10", " وما بعده."),
            listOf("السعر ", "12.50", " ريال (شامل الضريبة ", "5", "%).")
        )
        PDDocument().use { document ->
            val font = PDType0Font.load(document, context.assets.open("plex_sans_arabic_regular.ttf"))
            val page = PDPage().also(document::addPage)
            fun widthOf(text: String) = font.getStringWidth(text) / 1000 * 12
            PDPageContentStream(document, page).use { content ->
                content.setFont(font, 12f)
                lines.forEachIndexed { row, parts ->
                    // Once with the spaces in the text, and once with nothing but room between the words.
                    for (hasSpaces in listOf(true, false)) {
                        var right = 500f
                        for (part in if (hasSpaces) parts else parts.flatMap(::wordsOf)) {
                            right -= widthOf(part)
                            val seen = if (isArabic(part)) mirrored(part) else part
                            val room = if (hasSpaces) 0f else widthOf(seen.takeWhile { it == ' ' })
                            content.beginText()
                            content.newLineAtOffset(right + room, 700f - row * 60 - if (hasSpaces) 0 else 30)
                            content.showText(if (hasSpaces) seen else seen.trim())
                            content.endText()
                        }
                    }
                }
            }
            document.save(file)
        }
        val expected = lines.flatMap { line -> List(2) { line.joinToString("") } }
        assertEquals(expected, text(LocalPdf(file)).lines().filter { it.isNotBlank() }.map { it.trim() })
    }

    @Test
    fun aScannedPdfHasNoText() {
        assertEquals(ErrorCode.NoText, codeOf { text(sample("scanned.pdf")) })
    }

    @Test
    fun cancellingStopsInTheMiddle() {
        val sources = List(3) { sample("five-pages.pdf") }
        arranger.join(sources, null, output)
        val needed = checks
        assertTrue("$needed", needed > 20)
        for (stop in 1 until needed step needed / 20) {
            checks = 0
            stopAt = stop
            assertThrows("$stop", CancellationException::class.java) { arranger.join(sources, null, output) }
        }
    }

    @Test
    fun nothingIsLeftOpenOrLyingAround() {
        val work = folder.newFolder("own")
        PageArranger(
            PdfFiles(work) {
            }
        ) {}.join(listOf(sample("five-pages.pdf"), sample("three-pages.pdf")), null, output)
        assertEquals(emptyList<String>(), work.list().orEmpty().toList())
        assertNull(PDDocument.load(output).use { it.encryption })
    }
}
