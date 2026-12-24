package com.ta7weel.engine.office

import androidx.test.core.app.ApplicationProvider
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.engine.api.EngineEvent
import com.ta7weel.engine.office.MadeFiles.Companion.OPEN_DOCUMENT
import com.ta7weel.engine.office.MadeFiles.Companion.WORD
import com.ta7weel.engine.office.MadeFiles.Companion.relations
import com.ta7weel.engine.office.MadeFiles.Companion.words
import com.ta7weel.testing.OfficeSamples
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.random.Random
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Files that are made to harm, and files that are simply broken. */
@RunWith(RobolectricTestRunner::class)
class HostileFilesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val files by lazy { MadeFiles(folder) }

    /** A part of [megabytes] that takes a thousandth of that in the archive. */
    private fun bomb(
        part: String,
        before: String,
        after: String,
        megabytes: Int,
        others: Map<String, String> = emptyMap()
    ): File {
        val file = folder.newFile()
        ZipOutputStream(file.outputStream()).use { zip ->
            others.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray())
            }
            zip.putNextEntry(ZipEntry(part))
            zip.write(before.toByteArray())
            val spaces = ByteArray(1024 * 1024) { ' '.code.toByte() }
            repeat(megabytes) { zip.write(spaces) }
            zip.write(after.toByteArray())
        }
        return file
    }

    @Test(timeout = 20_000)
    fun anArchiveThatExpandsIsRefused() {
        val start = "<w:document $WORD><w:body>${words("Hello")}"
        val end = "</w:body></w:document>"
        // One says how large it gets, and the limit for that is not reached with the other.
        for (megabytes in listOf(300, 60)) {
            val file = bomb("word/document.xml", start, end, megabytes)
            assertTrue("${file.length()} bytes", file.length() < 400_000)
            assertEquals(ErrorCode.TooLarge, files.problem(file))
        }
    }

    @Test(timeout = 20_000)
    fun aTableThatExpandsIsRefused() {
        val rels = mapOf(
            "xl/workbook.xml" to
                "<workbook ${MadeFiles.RELATION_IDS}><sheets><sheet name=\"a\" r:id=\"s\"/></sheets></workbook>",
            "xl/_rels/workbook.xml.rels" to relations("s" to "worksheet:one.xml", "t" to "sharedStrings:strings.xml"),
            "xl/one.xml" to "<worksheet><sheetData/></worksheet>"
        )
        val file = bomb("xl/strings.xml", "<sst><si><t>", "</t></si></sst>", 60, rels)
        assertEquals(ErrorCode.TooLarge, files.problem(file, FileFormat.Xlsx, FileFormat.Csv))
    }

    /** A few letters can ask for a table of a million rows with ten thousand cells each. */
    @Test(timeout = 60_000)
    fun aTableThatRepeatsItselfIsRefused() {
        val cell = "<table:table-cell office:value-type=\"string\" table:number-columns-repeated=\"16000\">" +
            "<text:p>x</text:p></table:table-cell>"
        val table = "<table:table table:name=\"a\"><table:table-row table:number-rows-repeated=\"1000000\">" +
            "$cell</table:table-row></table:table>"
        val file = files.openDocument("spreadsheet", table)
        assertEquals(ErrorCode.TooLarge, files.problem(file, FileFormat.Ods, FileFormat.Csv))
        val text = files.openDocument("text", table.replace("16000", "900"))
        assertEquals(ErrorCode.TooLarge, files.problem(text, FileFormat.Odt))
    }

    /** Each table inside of another one makes the text a thousand times longer, and four are enough to fill a phone. */
    @Test(timeout = 20_000)
    fun tablesThatRepeatEachOtherAreRefused() {
        fun repeated(inside: String) = "<table:table><table:table-row>" +
            "<table:table-cell table:number-columns-repeated=\"900\">$inside</table:table-cell>" +
            "</table:table-row></table:table>"
        for (content in listOf("<text:p>x</text:p>", "")) {
            val file = files.openDocument("text", (1..20).fold(content) { inside, _ -> repeated(inside) })
            for (format in listOf(FileFormat.Txt, FileFormat.Html)) {
                assertEquals(ErrorCode.TooLarge, files.problem(file, FileFormat.Odt, format))
            }
        }
    }

    /** A long text in a row that is there a million times. */
    @Test(timeout = 20_000)
    fun aLongTextThatRepeatsItselfIsRefused() {
        val row = "<table:table-row table:number-rows-repeated=\"900000\"><table:table-cell><text:p>" +
            "word ".repeat(10_000) + "</text:p></table:table-cell></table:table-row>"
        val file = files.openDocument("text", "<table:table>$row</table:table>")
        assertEquals(ErrorCode.TooLarge, files.problem(file, FileFormat.Odt, FileFormat.Html))

        val numbers =
            "<w:numbering $WORD><w:abstractNum w:abstractNumId=\"0\"><w:lvl w:ilvl=\"0\"><w:lvlText w:val=\"" +
                "word ".repeat(10_000) + "\"/></w:lvl></w:abstractNum><w:num w:numId=\"1\">" +
                "<w:abstractNumId w:val=\"0\"/></w:num></w:numbering>"
        val listed = "<w:p><w:pPr><w:numPr><w:ilvl w:val=\"0\"/><w:numId w:val=\"1\"/></w:numPr></w:pPr>" +
            "<w:r><w:t>x</w:t></w:r></w:p>"
        val list = files.word(
            listed.repeat(30_000),
            "word/_rels/document.xml.rels" to relations("n" to "numbering:numbering.xml"),
            "word/numbering.xml" to numbers
        )
        assertEquals(ErrorCode.TooLarge, files.problem(list))
    }

    /** Programs cut a sentence into pieces. Nobody cuts it into so many, but it must not take hours. */
    @Test(timeout = 20_000)
    fun aParagraphInManyPiecesIsRead() {
        val random = Random(13)
        val pieces = List(1_000_000) { random.nextInt(100_000, 1_000_000).toString() }
        val file = files.word("<w:p>" + pieces.joinToString("") { "<w:r><w:t>$it</w:t></w:r>" } + "</w:p>")
        assertEquals(pieces.sumOf { it.length } + 1, files.text(file).length)
    }

    @Test(timeout = 20_000)
    fun manyNotesAreRead() {
        val count = 50_000
        val body = "<w:p>" + (1..count).joinToString("") { "<w:r><w:footnoteReference w:id=\"$it\"/></w:r>" } + "</w:p>"
        val notes = (1..count).joinToString("", "<w:footnotes $WORD>", "</w:footnotes>") {
            "<w:footnote w:id=\"$it\">${words("n$it")}</w:footnote>"
        }
        val file = files.word(
            body,
            "word/_rels/document.xml.rels" to relations("n" to "footnotes:footnotes.xml"),
            "word/footnotes.xml" to notes
        )
        assertTrue(files.text(file).endsWith("[$count] n$count\n"))
    }

    @Test
    fun anOutsideEntityIsRefused() {
        val secret = folder.newFile("secret.txt").apply { writeText("THE SECRET") }
        val declaration = "<!DOCTYPE x [<!ENTITY file SYSTEM \"file://${secret.path}\">]>"
        val word = "$declaration<w:document $WORD><w:body>${words("&file;")}</w:body></w:document>"
        val request = files.request(files.zip("word/document.xml" to word), FileFormat.Docx, FileFormat.Txt)
        assertEquals(ErrorCode.DamagedFile, (files.end(request) as EngineEvent.Failed).code)
        assertFalse("THE SECRET" in request.output.readText())

        // The declaration alone is enough, in any part that is read.
        val open =
            "$declaration<office:document-content $OPEN_DOCUMENT><office:body><office:text><text:p>Hello</text:p>" +
                "</office:text></office:body></office:document-content>"
        assertEquals(ErrorCode.DamagedFile, files.problem(files.zip("content.xml" to open), FileFormat.Odt))
        for (part in listOf("word/_rels/document.xml.rels", "_rels/.rels", "META-INF/manifest.xml")) {
            val file = files.word(words("Hello"), part to "$declaration<a/>")
            assertEquals(part, ErrorCode.DamagedFile, files.problem(file))
        }
        val strings = files.sheet(
            "<row><c t=\"s\"><v>0</v></c></row>",
            "xl/strings.xml" to "$declaration<sst><si><t>&file;</t></si></sst>"
        )
        assertEquals(ErrorCode.DamagedFile, files.problem(strings, FileFormat.Xlsx, FileFormat.Csv))
    }

    @Test(timeout = 20_000)
    fun entitiesThatGrowAreRefused() {
        val entities = (1..9).joinToString("") { "<!ENTITY e$it \"${"&e${it - 1};".repeat(10)}\">" }
        val text = "<!DOCTYPE x [<!ENTITY e0 \"ha\">$entities]><w:document $WORD><w:body>${words(
            "&e9;"
        )}</w:body></w:document>"
        assertEquals(ErrorCode.DamagedFile, files.problem(files.zip("word/document.xml" to text)))
        assertEquals("Without a declaration", ErrorCode.DamagedFile, files.problem(files.word(words("&unknown;"))))
    }

    @Test
    fun tooManyPartsAreRefused() {
        val parts = Array(20_001) { "$it" to "" }
        assertEquals(ErrorCode.TooLarge, files.problem(files.word(words("Hello"), *parts)))
    }

    @Test
    fun deepNestingIsRefused() {
        val deep = "<w:sdt>".repeat(5_000) + words("Hello") + "</w:sdt>".repeat(5_000)
        assertEquals(ErrorCode.DamagedFile, files.problem(files.word(deep)))
    }

    /** A document can point anywhere, and nothing there is ever opened. */
    @Test
    fun outsideAddressesAreNotOpened() {
        val body = "<w:p><w:hyperlink r:id=\"a\"><w:r><w:t>one</w:t></w:r></w:hyperlink>" +
            "<w:hyperlink r:id=\"b\"><w:r><w:t>two</w:t></w:r></w:hyperlink></w:p>"
        val file = files.word(
            body,
            "word/_rels/document.xml.rels" to relations(
                "a" to "hyperlink:javascript:alert(1)",
                "b" to "hyperlink:https://example.com/\"onclick=\"x".replace("\"", "&quot;"),
                "c" to "styles:https://example.com/styles.xml"
            )
        )
        val html = files.text(file, to = FileFormat.Html)
        assertFalse("javascript" in html)
        assertTrue(html, "one<a href=\"https://example.com/&quot;onclick=&quot;x\"" in html)
    }

    @Test
    fun brokenFilesAreNamed() {
        val whole = OfficeSamples(ApplicationProvider.getApplicationContext()).bytes("report.docx")
        fun code(content: ByteArray) = files.problem(folder.newFile().apply { writeBytes(content) })
        assertEquals("Cut off", ErrorCode.DamagedFile, code(whole.copyOf(whole.size / 2)))
        assertEquals("Nothing", ErrorCode.DamagedFile, code(ByteArray(0)))
        assertEquals("No archive", ErrorCode.DamagedFile, code("Hello".toByteArray()))
        assertEquals("Another archive", ErrorCode.DamagedFile, files.problem(files.zip("a.txt" to "a")))
        assertEquals(
            "Cut off inside",
            ErrorCode.DamagedFile,
            files.problem(files.zip("word/document.xml" to "<w:document $WORD><w:body>"))
        )
        val old =
            byteArrayOf(
                0xD0.toByte(),
                0xCF.toByte(),
                0x11,
                0xE0.toByte(),
                0xA1.toByte(),
                0xB1.toByte(),
                0x1A,
                0xE1.toByte()
            )
        assertEquals("An old file with a new name", ErrorCode.UnsupportedFormat, code(old + ByteArray(2000)))
        assertEquals("Gone", ErrorCode.InputUnreadable, files.problem(File(folder.root, "gone")))
        val manifest = "<m:manifest xmlns:m=\"m\"><m:file-entry><m:encryption-data/></m:file-entry></m:manifest>"
        val locked = files.zip("META-INF/manifest.xml" to manifest, "content.xml" to "\u0001\u0002")
        assertEquals("Locked", ErrorCode.PasswordNeeded, files.problem(locked, FileFormat.Odt))
    }

    /** Stage 13 repeats this with many more. */
    @Test
    fun randomChangesNeverCrash() {
        val samples = OfficeSamples(ApplicationProvider.getApplicationContext())
        val random = Random(12)
        for ((name, from, to) in listOf(
            Triple("report.docx", FileFormat.Docx, FileFormat.Html),
            Triple("report.odt", FileFormat.Odt, FileFormat.Txt),
            Triple("slides.pptx", FileFormat.Pptx, FileFormat.Html),
            Triple("table.xlsx", FileFormat.Xlsx, FileFormat.Csv),
            Triple("table.ods", FileFormat.Ods, FileFormat.Csv)
        )) {
            val parts = ZipFile(samples.copyTo(folder.root, name)).use { zip ->
                zip.entries().toList().filter { it.name.endsWith(".xml") || it.name.endsWith(".rels") }
                    .associate { it.name to zip.getInputStream(it).use { part -> part.readBytes() } }
            }
            repeat(60) { round ->
                val file = folder.newFile()
                ZipOutputStream(file.outputStream()).use { zip ->
                    for ((part, content) in parts) {
                        zip.putNextEntry(ZipEntry(part))
                        val changed = content.copyOf()
                        if (random.nextInt(3) == 0) repeat(random.nextInt(1, 4)) { change(changed, random) }
                        zip.write(changed)
                    }
                }
                val end = files.end(files.request(file, from, to))
                // Unknown is what an error in the code would be called.
                assertNotEquals("$name, round $round: $end", ErrorCode.Unknown, (end as? EngineEvent.Failed)?.code)
                file.delete()
            }
        }
    }

    private fun change(content: ByteArray, random: Random) {
        val at = random.nextInt(content.size)
        when (random.nextInt(3)) {
            0 -> content[at] = random.nextInt(256).toByte()

            1 -> content[at] = "<>&\"0-/ "[random.nextInt(8)].code.toByte()

            // Something from another place takes its place.
            else -> {
                val length = random.nextInt(1, 40).coerceAtMost(content.size - at)
                val from = random.nextInt(content.size - length + 1)
                content.copyInto(content, at, from, from + length)
            }
        }
    }

    @Test(timeout = 60_000)
    fun cancellingStopsWithinTwoSeconds() = runBlocking {
        val rows = StringBuilder()
        repeat(300_000) { rows.append("<row><c><v>$it</v></c><c><v>${it * 7}</v></c></row>") }
        val request = files.request(files.sheet(rows.toString()), FileFormat.Xlsx, FileFormat.Csv)
        val converter = OfficeConverter(ApplicationProvider.getApplicationContext<android.content.Context>())
        val job = launch(Dispatchers.IO) { converter.convert(request).collect {} }
        delay(300)
        assertTrue("Still at work", job.isActive)
        val mark = TimeSource.Monotonic.markNow()
        job.cancelAndJoin()
        assertTrue("${mark.elapsedNow()}", mark.elapsedNow() < 2.seconds)
        assertFalse(File(request.output.path + ".work").exists())
    }
}
