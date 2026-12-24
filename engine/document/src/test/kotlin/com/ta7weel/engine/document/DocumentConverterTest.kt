package com.ta7weel.engine.document

import android.content.Context
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.ConvertRequest
import com.ta7weel.engine.api.DocumentOptions
import com.ta7weel.engine.api.EngineEvent
import com.ta7weel.engine.api.InputRef
import com.ta7weel.engine.api.PageMargin
import com.ta7weel.engine.api.PagePick
import com.ta7weel.engine.api.Paper
import com.ta7weel.engine.api.Passwords
import com.ta7weel.engine.api.Quality
import com.ta7weel.engine.api.Turn
import com.ta7weel.engine.document.text.PictureSheets
import com.ta7weel.engine.document.text.TextPages
import com.ta7weel.engine.document.text.testFonts
import com.ta7weel.testing.DocumentSamples
import com.ta7weel.testing.PictureSamples
import com.ta7weel.testing.assertLooksLike
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Everything but drawing and opening pages with Android's own PDF classes, which exist only on a phone. */
@RunWith(RobolectricTestRunner::class)
class DocumentConverterTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val documents = DocumentSamples(context)
    private val pictures = PictureSamples(context)
    private val passwords = Passwords()
    private val tools = DeskTools(context)
    private val converter = DocumentConverter(context.contentResolver, passwords, tools)
    private lateinit var job: File
    private lateinit var output: File
    private var next = 0

    @Before
    fun prepare() {
        PDFBoxResourceLoader.init(context)
        job = folder.newFolder("job")
        output = File(job, "result")
    }

    private fun convert(
        names: List<String>,
        target: FileFormat,
        options: DocumentOptions = DocumentOptions(),
        quality: Quality = Quality.High
    ): List<EngineEvent> {
        val inputs = names.mapIndexed { index, name ->
            val file = File(folder.root, "$index-$name")
            file.writeBytes(
                if (name in
                    listOf("photo.jpg", "turned-6.jpg", "see-through.png")
                ) {
                    pictures.bytes(name)
                } else {
                    documents.bytes(name)
                }
            )
            InputRef(Uri.fromFile(file), checkNotNull(FileFormat.fromName(name)))
        }
        val request = ConvertRequest(
            inputs.first(),
            target,
            ConversionOptions(quality, document = options),
            output,
            inputs.drop(1),
            newFile = { File(job, "part-${next++}") }
        )
        return runBlocking { converter.convert(request).toList() }.also { events ->
            assertFalse("Something is left", File(job, "result.work").exists())
            assertTrue("$events", events.dropLast(1).all { it is EngineEvent.Progress })
        }
    }

    private fun codeOf(events: List<EngineEvent>) = (events.last() as EngineEvent.Failed).code

    private fun words(file: File) = PDDocument.load(file).use { document ->
        val text = PDFTextStripper().getText(document)
        DocumentSamples.WORDS.filter { "the word $it" in text }
    }

    private val PDPage.picture: PDImageXObject
        get() = resources.xObjectNames.map { resources.getXObject(it) }.single() as PDImageXObject

    @Test
    fun photosBecomePagesInTheirOrder() {
        val events = convert(listOf("photo.jpg", "turned-6.jpg", "see-through.png"), FileFormat.Pdf)
        assertEquals(EngineEvent.Output(), events.last())
        assertTrue("$events", EngineEvent.Progress(66) in events)
        PDDocument.load(output).use { document ->
            val shapes = document.pages.map { it.mediaBox.width to it.mediaBox.height }
            // The camera was turned for the second one, but it shows the same as the first.
            assertEquals(List(3) { 842f to 595f }, shapes)
            for (page in document.pages.take(2)) {
                val bytes = page.picture.cosObject.createRawInputStream().use { it.readBytes() }
                val picture = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) {
                        decoder,
                        _,
                        _
                    ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
                assertLooksLike(pictures.reference(), picture)
            }
        }
    }

    @Test
    fun aPhotoKeepsNothingAboutItsPlaceInThePdf() {
        val file = File(folder.root, "details.jpg").apply { writeBytes(pictures.bytes("details.jpg")) }
        val request =
            ConvertRequest(InputRef(Uri.fromFile(file), FileFormat.Jpeg), FileFormat.Pdf, ConversionOptions(), output)
        runBlocking { converter.convert(request).toList() }
        val everything = output.readBytes().toString(Charsets.ISO_8859_1)
        for (secret in PictureSamples.SECRETS + PictureSamples.CAMERA + PictureSamples.DATE + "Exif") {
            assertFalse(secret, secret in everything)
        }
    }

    @Test
    fun paperMarginAndOrderAreTheChosenOnes() {
        val pages = listOf(PagePick(1, 0, Turn.Right), PagePick(0, 0))
        convert(
            listOf("photo.jpg", "photo.jpg"),
            FileFormat.Pdf,
            DocumentOptions(Paper.Letter, PageMargin.None, pages = pages)
        )
        PDDocument.load(output).use { document ->
            assertEquals(
                listOf(612f to 792f, 792f to 612f),
                document.pages.map {
                    it.mediaBox.width to
                        it.mediaBox.height
                }
            )
        }
        convert(listOf("photo.jpg"), FileFormat.Pdf, DocumentOptions(Paper.Picture, PageMargin.Wide))
        PDDocument.load(output).use { document ->
            val box: PDRectangle = document.getPage(0).mediaBox
            assertEquals(4f / 3, (box.width - 108) / (box.height - 108), 0.01f)
            assertEquals(COSName.DCT_DECODE, document.getPage(0).picture.cosObject.filters)
        }
    }

    @Test
    fun aPhotoBetweenPdfsBecomesAPage() {
        val pages = listOf(PagePick(1, 0), PagePick(0, 2), PagePick(2, 0))
        val events =
            convert(
                listOf("three-pages.pdf", "photo.jpg", "five-pages.pdf"),
                FileFormat.Pdf,
                DocumentOptions(pages = pages)
            )
        assertEquals(EngineEvent.Output(), events.last())
        assertEquals(listOf("apple", "cherry"), words(output))
        assertEquals(3, tools.countPages(output))
    }

    @Test
    fun everyPageCanBecomeAFile() {
        val end = convert(listOf("three-pages.pdf"), FileFormat.Pdf, DocumentOptions(everyPage = true)).last()
        val parts = (end as EngineEvent.Output).parts
        assertEquals(listOf(listOf("apple"), listOf("banana"), listOf("cherry")), parts.map(::words))
    }

    @Test
    fun newFilesStartWhereTheUserSaysAcrossSeveralInputs() {
        val pages = listOf(PagePick(0, 0), PagePick(1, 4), PagePick(0, 1, startsFile = true))
        val end = convert(
            listOf("three-pages.pdf", "five-pages.pdf"),
            FileFormat.Pdf,
            DocumentOptions(pages = pages)
        ).last()
        val parts = (end as EngineEvent.Output).parts
        assertEquals(listOf(listOf("apple", "elder"), listOf("banana")), parts.map(::words))
    }

    @Test
    fun theProblemIsNamed() {
        fun code(name: String, target: FileFormat = FileFormat.Pdf, options: DocumentOptions = DocumentOptions()) =
            codeOf(convert(listOf(name), target, options))
        assertEquals(ErrorCode.PasswordNeeded, code("locked.pdf"))
        assertEquals(ErrorCode.PasswordNeeded, code("locked.pdf", FileFormat.Txt))
        assertEquals(ErrorCode.PasswordNeeded, code("locked.pdf", FileFormat.Jpeg))
        // The app was closed, and with it the password is gone.
        val forgotten = DocumentOptions(passwordKeys = listOf("a key from yesterday"))
        assertEquals(ErrorCode.PasswordNeeded, code("locked.pdf", options = forgotten))
        assertEquals(ErrorCode.DamagedFile, code("cut-off.pdf"))
        assertEquals(ErrorCode.DamagedFile, code("cut-off.pdf", FileFormat.Txt))
        assertEquals(ErrorCode.DamagedFile, code("cut-off.pdf", FileFormat.Png))
        assertEquals(ErrorCode.DamagedFile, code("not-a-pdf.pdf"))
        assertEquals(ErrorCode.NotAllowed, code("restricted.pdf"))
        assertEquals(ErrorCode.NotAllowed, code("restricted.pdf", FileFormat.Jpeg))
        assertEquals(ErrorCode.NoText, code("scanned.pdf", FileFormat.Txt))
    }

    @Test
    fun aPasswordOpensOnlyItsOwnFile() {
        val key = passwords.keep(DocumentSamples.PASSWORD)
        val names = listOf("three-pages.pdf", "locked.pdf")
        val end = convert(names, FileFormat.Pdf, DocumentOptions(passwordKeys = listOf(null, key))).last()
        assertEquals(EngineEvent.Output(), end)
        assertEquals(6, tools.countPages(output))
        assertEquals(
            ErrorCode.PasswordNeeded,
            codeOf(convert(names, FileFormat.Pdf, DocumentOptions(passwordKeys = listOf(key, null))))
        )
    }

    @Test
    fun aGoneFileIsNamed() {
        val gone = InputRef(Uri.fromFile(File(folder.root, "gone")), FileFormat.Pdf)
        val request = ConvertRequest(gone, FileFormat.Txt, ConversionOptions(), output)
        assertEquals(ErrorCode.InputUnreadable, codeOf(runBlocking { converter.convert(request).toList() }))
    }

    @Test
    fun textsBecomePages() {
        for (name in listOf("mixed.txt", "notes.md", "table.csv")) {
            assertEquals(name, EngineEvent.Output(), convert(listOf(name), FileFormat.Pdf).last())
            assertEquals(name, 1, tools.countPages(output))
        }
    }

    @Test
    fun aWebPageThatCannotBePrintedStillBecomesAPdf() {
        assertEquals(EngineEvent.Output(), convert(listOf("page.html"), FileFormat.Pdf).last())
        val text = tools.lastText.toString()
        assertTrue(text, "تقرير قصير Report" in text && "A last line in English." in text)
        // Neither the title of the window nor the rules for colours are part of the text.
        assertFalse(text, "color" in text || "<" in text)
    }

    @Test
    fun onlyFormatsThatThePhoneReadsAreOffered() = runBlocking {
        val all = converter.capabilities().associate { it.target to it.sources }
        assertEquals(setOf(FileFormat.Pdf, FileFormat.Jpeg, FileFormat.Png, FileFormat.Txt), all.keys)
        assertTrue(FileFormat.Jpeg in all.getValue(FileFormat.Pdf))
        assertFalse(FileFormat.Svg in all.getValue(FileFormat.Pdf))
        assertFalse(FileFormat.Docx in all.getValue(FileFormat.Pdf))
    }
}

/** Takes the place of what only a phone has. */
internal class DeskTools(private val context: Context) : DocumentConverter.Tools {
    var lastText: CharSequence = ""

    override fun canRead(picture: FileFormat) = ImageDecoder.isMimeTypeSupported(picture.mimeType)

    override fun countPages(pdf: File) = PDDocument.load(pdf).use { it.numberOfPages }

    override fun writeText(
        text: String,
        format: FileFormat,
        options: DocumentOptions,
        newPart: () -> File,
        checkStop: () -> Unit,
        onPart: (Int, Int) -> Unit
    ): List<File> {
        val sheets = PictureSheets(595, 842)
        val pages = TextPages(testFonts(context), checkStop)
        if (format == FileFormat.Html) {
            lastText = HtmlGuard.textOf(text)
            pages.write(lastText, 54, sheets)
        } else {
            pages.write(text, format, 54, { sheets }, onPart)
        }
        val file = newPart()
        PDDocument().use { document ->
            sheets.pages.forEach { _ -> document.addPage(PDPage()) }
            document.save(file)
        }
        return listOf(file)
    }

    override suspend fun writePage(html: String, options: DocumentOptions, output: File): Unit =
        throw IOException("There is no WebView")
}
