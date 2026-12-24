package com.ta7weel.engine.office

import android.content.ContentResolver
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.ConvertRequest
import com.ta7weel.engine.api.EngineEvent
import com.ta7weel.engine.api.InputRef
import com.ta7weel.engine.office.pages.PageMaker
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.rules.TemporaryFolder

/** A phone without LibreOffice. */
internal object NoPages : PageMaker {
    override val isAvailable = false

    override suspend fun makePdf(input: File, output: File): Unit = error("Nobody may ask for pages here")
}

/** Small Office files that a test puts together itself, and what becomes of them. */
internal class MadeFiles(private val folder: TemporaryFolder, private val pages: PageMaker = NoPages) {
    private val resolver: ContentResolver =
        ApplicationProvider.getApplicationContext<android.content.Context>().contentResolver

    fun zip(vararg parts: Pair<String, String>): File = folder.newFile().also { file ->
        ZipOutputStream(file.outputStream()).use { zip ->
            parts.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray())
            }
        }
    }

    fun word(body: String, vararg parts: Pair<String, String>): File =
        zip("word/document.xml" to "<w:document $WORD><w:body>$body</w:body></w:document>", *parts)

    fun sheet(rows: String, vararg parts: Pair<String, String>): File = zip(
        "xl/workbook.xml" to "<workbook $RELATION_IDS><sheets><sheet name=\"One\" r:id=\"s\"/></sheets></workbook>",
        "xl/_rels/workbook.xml.rels" to relations(
            "s" to "worksheet:worksheets/one.xml",
            "t" to "styles:styles.xml",
            "u" to "sharedStrings:strings.xml"
        ),
        "xl/worksheets/one.xml" to "<worksheet><sheetData>$rows</sheetData></worksheet>",
        *parts
    )

    fun openDocument(kind: String, content: String, styles: String = ""): File = zip(
        "content.xml" to "<office:document-content $OPEN_DOCUMENT><office:automatic-styles>$styles" +
            "</office:automatic-styles><office:body><office:$kind>$content</office:$kind></office:body>" +
            "</office:document-content>"
    )

    fun request(file: File, from: FileFormat, to: FileFormat) = ConvertRequest(
        InputRef(Uri.fromFile(file), from),
        to,
        ConversionOptions(),
        folder.newFile()
    ) { folder.newFile() }

    fun end(request: ConvertRequest): EngineEvent =
        runBlocking { OfficeConverter(resolver, pages).convert(request).toList() }.last()

    fun text(file: File, from: FileFormat = FileFormat.Docx, to: FileFormat = FileFormat.Txt): String {
        val request = request(file, from, to)
        val end = end(request)
        check(end == EngineEvent.Output()) { "$end" }
        return request.output.readText()
    }

    fun problem(file: File, from: FileFormat = FileFormat.Docx, to: FileFormat = FileFormat.Txt): ErrorCode? =
        (end(request(file, from, to)) as? EngineEvent.Failed)?.code

    companion object {
        const val WORD = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\" " +
            "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" " +
            "xmlns:mc=\"http://schemas.openxmlformats.org/markup-compatibility/2006\""
        const val RELATION_IDS =
            "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\""
        const val OPEN_DOCUMENT = "xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\" " +
            "xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\" " +
            "xmlns:table=\"urn:oasis:names:tc:opendocument:xmlns:table:1.0\" " +
            "xmlns:style=\"urn:oasis:names:tc:opendocument:xmlns:style:1.0\" " +
            "xmlns:draw=\"urn:oasis:names:tc:opendocument:xmlns:drawing:1.0\" " +
            "xmlns:xlink=\"http://www.w3.org/1999/xlink\" " +
            "xmlns:calcext=\"urn:org:documentfoundation:names:experimental:calc:xmlns:calcext:1.0\""

        fun words(text: String) = "<w:p><w:r><w:t>$text</w:t></w:r></w:p>"

        /** Each one is an id, and then its type and its target. A target with a scheme lies outside. */
        fun relations(vararg all: Pair<String, String>) = all.joinToString("", "<Relationships>", "</Relationships>") {
            val (type, target) = it.second.split(':', limit = 2)
            val mode = if (':' in target) " TargetMode=\"External\"" else ""
            "<Relationship Id=\"${it.first}\" Type=\"http://x/relationships/$type\" Target=\"$target\"$mode/>"
        }
    }
}
