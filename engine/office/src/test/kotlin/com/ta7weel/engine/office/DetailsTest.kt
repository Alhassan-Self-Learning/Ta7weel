package com.ta7weel.engine.office

import com.ta7weel.core.model.FileFormat
import com.ta7weel.engine.office.MadeFiles.Companion.relations
import com.ta7weel.engine.office.MadeFiles.Companion.words
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What the samples do not have, one small file for each. */
@RunWith(RobolectricTestRunner::class)
class DetailsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val files by lazy { MadeFiles(folder) }

    private fun run(content: String, look: String = "") = "<w:r><w:rPr>$look</w:rPr>$content</w:r>"

    @Test
    fun aHeadingCanHaveANumberFromItsStyle() {
        val body = listOf(
            "One" to "H1",
            "Two" to "H2",
            "Three" to "H2",
            "Four" to "H1",
            "Five" to "H2"
        ).joinToString("") {
            "<w:p><w:pPr><w:pStyle w:val=\"${it.second}\"/></w:pPr><w:r><w:t>${it.first}</w:t></w:r></w:p>"
        }
        val file = files.word(
            body,
            "word/_rels/document.xml.rels" to relations("a" to "styles:styles.xml", "b" to "numbering:numbering.xml"),
            "word/styles.xml" to "<w:styles ${MadeFiles.WORD}>" +
                "<w:style w:styleId=\"H1\"><w:pPr><w:numPr><w:numId w:val=\"5\"/></w:numPr>" +
                "<w:outlineLvl w:val=\"0\"/></w:pPr></w:style>" +
                "<w:style w:styleId=\"H2\"><w:basedOn w:val=\"H1\"/><w:pPr><w:outlineLvl w:val=\"1\"/></w:pPr>" +
                "</w:style></w:styles>",
            "word/numbering.xml" to "<w:numbering ${MadeFiles.WORD}><w:abstractNum w:abstractNumId=\"1\">" +
                "<w:lvl w:ilvl=\"0\"><w:start w:val=\"4\"/><w:numFmt w:val=\"upperRoman\"/>" +
                "<w:lvlText w:val=\"Part %1\"/><w:pStyle w:val=\"H1\"/></w:lvl>" +
                "<w:lvl w:ilvl=\"1\"><w:start w:val=\"1\"/><w:numFmt w:val=\"arabicAbjad\"/>" +
                "<w:lvlText w:val=\"%1.%2)\"/><w:isLgl/>" +
                "<w:pStyle w:val=\"H2\"/></w:lvl>" +
                "</w:abstractNum><w:num w:numId=\"5\"><w:abstractNumId w:val=\"1\"/></w:num></w:numbering>"
        )
        val html = files.text(file, to = FileFormat.Html)
        val headings = Regex("<h(\\d)[^>]*>(.*?)</h").findAll(html).map { it.groupValues[1] + " " + it.groupValues[2] }
        assertEquals(
            listOf("1 Part IV One", "2 4.1) Two", "2 4.2) Three", "1 Part V Four", "2 5.1) Five"),
            headings.toList()
        )
    }

    /** Two lists of the same kind go on, unless the second says that it starts again. */
    @Test
    fun aListStartsAgainWhenItSaysSo() {
        fun item(list: Int) = "<w:p><w:pPr><w:numPr><w:ilvl w:val=\"0\"/><w:numId w:val=\"$list\"/></w:numPr></w:pPr>" +
            "<w:r><w:t>x</w:t></w:r></w:p>"
        val file = files.word(
            item(1) + item(1) + item(2) + item(3) + item(3) + item(0),
            "word/_rels/document.xml.rels" to relations("b" to "numbering:/word/numbering.xml"),
            "word/numbering.xml" to "<w:numbering ${MadeFiles.WORD}><w:abstractNum w:abstractNumId=\"1\">" +
                "<w:lvl w:ilvl=\"0\"><w:start w:val=\"1\"/><w:numFmt w:val=\"decimal\"/>" +
                "<w:lvlText w:val=\"%1-\"/></w:lvl>" +
                "</w:abstractNum>" +
                "<w:num w:numId=\"1\"><w:abstractNumId w:val=\"1\"/></w:num>" +
                "<w:num w:numId=\"2\"><w:abstractNumId w:val=\"1\"/></w:num>" +
                "<w:num w:numId=\"3\"><w:abstractNumId w:val=\"1\"/><w:lvlOverride w:ilvl=\"0\">" +
                "<w:startOverride w:val=\"7\"/>" +
                "</w:lvlOverride></w:num></w:numbering>"
        )
        assertEquals("1- x\n2- x\n3- x\n7- x\n8- x\nx\n", files.text(file))
    }

    /** The three rules come from a public test file that says beside each item which number Word shows. */
    @Test
    fun listsWithUnusualRules() {
        fun item(level: Int) =
            "<w:p><w:pPr><w:numPr><w:ilvl w:val=\"$level\"/><w:numId w:val=\"1\"/></w:numPr></w:pPr>" +
                "<w:r><w:t>x</w:t></w:r></w:p>"

        fun level(at: Int, format: String, text: String, more: String) =
            "<w:lvl w:ilvl=\"$at\">$more<w:numFmt w:val=\"$format\"/><w:lvlText w:val=\"$text\"/></w:lvl>"
        val one = "<w:start w:val=\"1\"/>"
        val file = files.word(
            listOf(0, 0, 1, 2, 2, 1, 2, 0, 2, 1).joinToString("", transform = ::item),
            "word/_rels/document.xml.rels" to relations("b" to "numbering:/word/numbering.xml"),
            "word/numbering.xml" to "<w:numbering ${MadeFiles.WORD}><w:abstractNum w:abstractNumId=\"1\">" +
                level(0, "ordinal", "%1", "") + level(1, "lowerLetter", "%1.%2", one) +
                level(2, "upperRoman", "%2.%3", "$one<w:lvlRestart w:val=\"0\"/>") +
                "</w:abstractNum><w:num w:numId=\"1\"><w:abstractNumId w:val=\"1\"/></w:num></w:numbering>"
        )
        assertEquals(
            // Without a start it is 0, the third level never starts again, and a level left out has begun.
            listOf("0th", "1st", "1st.a", "a.I", "a.II", "1st.b", "b.III", "2nd", "a.IV", "2nd.b"),
            files.text(file).trim().lines().map { it.trim().substringBefore(' ') }
        )
    }

    @Test
    fun switchesCanBeOffAndArabicHasItsOwn() {
        val body = "<w:p>" + run("<w:t>a</w:t>", "<w:b w:val=\"0\"/>") + run("<w:t>b</w:t>", "<w:b/>") +
            run("<w:t>ج</w:t>", "<w:rtl/><w:bCs/>") + run("<w:t>د</w:t>", "<w:rtl/><w:b/>") + "</w:p>"
        assertTrue("a<b>bج</b>د</p>" in files.text(files.word(body), to = FileFormat.Html))
    }

    @Test
    fun deletedRowsAndMovedTextAreGone() {
        fun row(text: String, look: String = "") = "<w:tr><w:trPr>$look</w:trPr><w:tc>${words(text)}</w:tc></w:tr>"
        val body = "<w:tbl>${row("stays")}${row("goes", "<w:del/>")}</w:tbl>" +
            "<w:p><w:moveFrom><w:r><w:t>old place</w:t></w:r></w:moveFrom><w:moveTo><w:r><w:t>new place</w:t>" +
            "</w:r></w:moveTo></w:p>" +
            "<w:p><w:r><w:instrText>PAGE</w:instrText></w:r><w:r><w:t>field</w:t></w:r></w:p>"
        assertEquals("stays\n\nnew place\nfield\n", files.text(files.word(body)))
    }

    /** A cell that goes on from nothing is a fault, and its text is still text. */
    @Test
    fun brokenTablesLoseNoText() {
        fun cell(text: String, look: String) = "<w:tc><w:tcPr>$look</w:tcPr>${words(text)}</w:tc>"
        val body = "<w:tbl><w:tr>${cell("a", "<w:vMerge/>")}${cell("b", "<w:gridSpan w:val=\"99999\"/>")}</w:tr>" +
            "</w:tbl>"
        assertEquals("a\tb", files.text(files.word(body)).trim())
        val short = "<w:tbl><w:tr>${cell("a", "")}</w:tr>" +
            "<w:tr>${cell("b", "")}${cell("c", "<w:vMerge/>")}</w:tr></w:tbl>"
        assertEquals("a\nb\tc", files.text(files.word(short)).trim())
    }

    @Test
    fun aHtmlPageHasATitleWithoutAnyHeading() {
        val html = files.text(files.word(words("First &lt;line&gt;") + words("Second")), to = FileFormat.Html)
        assertTrue(html, "<title>First &lt;line&gt;</title>" in html)
    }

    @Test
    fun openDocumentListsAndSpaces() {
        val styles = "<text:list-style style:name=\"L\">" +
            "<text:list-level-style-number text:level=\"1\" style:num-format=\"1\" " +
            "style:num-suffix=\".\"/><text:list-level-style-number text:level=\"2\" style:num-format=\"a\" " +
            "text:display-levels=\"2\"/></text:list-style>" +
            "<style:style style:name=\"No\" style:family=\"text\"><style:text-properties text:display=\"none\"/>" +
            "</style:style>"
        fun item(text: String) = "<text:list-item><text:p>$text</text:p></text:list-item>"
        val content = "<text:list text:style-name=\"L\">${item("one")}<text:list-item><text:p>two</text:p>" +
            "<text:p>more</text:p>" +
            "<text:list>${item("in")}</text:list></text:list-item></text:list>" +
            "<text:p>  between \n  lines<text:s text:c=\"2\"/> end" +
            "<text:span text:style-name=\"No\">HIDDEN</text:span></text:p>" +
            "<text:list text:style-name=\"L\" text:continue-numbering=\"true\">${item("three")}</text:list>" +
            "<text:list text:style-name=\"L\">${item("again")}</text:list>"
        assertEquals(
            "1. one\n2. two\nmore\n  2.a in\nbetween lines   end\n3. three\n1. again\n",
            files.text(files.openDocument("text", content, styles), FileFormat.Odt)
        )
    }

    @Test
    fun openDocumentFormulas() {
        val math = "<math><semantics><mrow><mfrac><mrow><mi>a</mi><mo>+</mo><mi>b</mi></mrow><mn>2</mn></mfrac>" +
            "<mo>=</mo>" +
            "<msup><mi>c</mi><mn>2</mn></msup></mrow><annotation>{a+b} over 2 = c^2</annotation></semantics></math>"
        val body = "<office:document-content ${MadeFiles.OPEN_DOCUMENT}><office:body><office:text>" +
            "<text:p>So <draw:frame>" +
            "<draw:object xlink:href=\"./Object 1\"/></draw:frame></text:p></office:text></office:body>" +
            "</office:document-content>"
        // Old OpenOffice names a document type, and declares nothing in it.
        val named = "<!DOCTYPE math:math PUBLIC \"-//OpenOffice.org//DTD Modified W3C MathML 1.01//EN\" \"math.dtd\">"
        for (start in listOf("", named)) {
            val file = files.zip("content.xml" to body, "Object 1/content.xml" to start + math)
            assertEquals("So (a+b)/2=c^2\n", files.text(file, FileFormat.Odt))
        }
    }

    @Test
    fun excelTextKeepsItsSigns() {
        val rows = "<row r=\"2\"><c r=\"B2\" t=\"inlineStr\"><is><r><t>one_x000D_\n</t></r><r><t>two_x0041_</t>" +
            "</r><rPh><t>no</t></rPh></is></c>" +
            "<c t=\"b\"><v>1</v></c><c r=\"F2\" t=\"e\"><v>#REF!</v></c><c t=\"d\"><v>2026-07-15T14:30:00Z</v>" +
            "</c></row>" +
            "<row><c><v>7</v></c></row>"
        assertEquals(
            "\uFEFF,,,,,,\r\n,\"one\ntwoA\",TRUE,,,#REF!,2026-07-15 14:30:00\r\n7,,,,,,\r\n",
            files.text(files.sheet(rows), FileFormat.Xlsx, FileFormat.Csv)
        )
    }

    /** Seen in real files, which Excel opens. */
    @Test
    fun tablesOfCarelessPrograms() {
        val file = files.zip(
            "xl\\workbook.xml" to
                "<workbook ${MadeFiles.RELATION_IDS}><sheets><sheet name=\"a\" r:id=\"s\"/></sheets>" +
                "</workbook>",
            "xl\\_rels\\workbook.xml.rels" to
                relations("s" to "worksheet:worksheets/One.xml", "t" to "sharedStrings:sharedStrings.xml"),
            "xl\\sharedstrings.xml" to "<sst><si><t>text</t></si></sst>",
            "xl\\worksheets\\one.xml" to "<worksheet><sheetData><row><c t=\"s\"><v>0</v></c><c t=\"s\"><v/></c>" +
                "<c><v> </v></c><c><v>3</v></c></row></sheetData></worksheet>"
        )
        assertEquals("\uFEFFtext,,,3\r\n", files.text(file, FileFormat.Xlsx, FileFormat.Csv))
    }

    @Test
    fun oldMacFilesCountFromAnotherYear() {
        val file = files.zip(
            "xl/workbook.xml" to "<workbook ${MadeFiles.RELATION_IDS}><workbookPr date1904=\"1\"/><sheets>" +
                "<sheet name=\"a\" r:id=\"s\"/></sheets></workbook>",
            "xl/_rels/workbook.xml.rels" to relations("s" to "worksheet:one.xml", "t" to "styles:styles.xml"),
            "xl/styles.xml" to "<styleSheet><cellXfs><xf numFmtId=\"0\"/><xf numFmtId=\"14\"/></cellXfs></styleSheet>",
            "xl/one.xml" to "<worksheet><sheetData><row><c s=\"1\"><v>44756</v></c></row></sheetData></worksheet>"
        )
        assertEquals("\uFEFF2026-07-15\r\n", files.text(file, FileFormat.Xlsx, FileFormat.Csv))
    }

    /** One forgotten cell at the end of the sheet must not make a file of sixteen gigabytes. */
    @Test
    fun aLonelyCellFarAwayMakesNoHugeFile() {
        val far = "<row r=\"1\"><c r=\"A1\"><v>1</v></c></row><row r=\"1000000\"><c r=\"XFD1000000\"><v>2</v></c></row>"
        val request = files.request(files.sheet(far), FileFormat.Xlsx, FileFormat.Csv)
        files.end(request)
        assertTrue("${request.output.length()}", request.output.length() in 1_999_998..2_100_000)
        assertFalse(request.output.readText().substringBefore("\r\n").contains(","))
    }

    @Test
    fun openDocumentRowsAndCellsThatRepeat() {
        val cell = "<table:table-cell office:value-type=\"float\" office:value=\"5\" calcext:value-type=\"float\" " +
            "table:number-columns-repeated=\"2\"><office:annotation><text:p>COMMENT</text:p></office:annotation>" +
            "<text:p>5</text:p></table:table-cell>"
        val empty = "<table:table-cell table:number-columns-repeated=\"16382\"/>"
        val table = "<table:table table:name=\"a\"><table:table-header-rows>" +
            "<table:table-row table:number-rows-repeated=\"2\">$cell$empty" +
            "</table:table-row></table:table-header-rows>" +
            "<table:table-row table:number-rows-repeated=\"1048570\">$empty" +
            "</table:table-row></table:table>"
        assertEquals(
            "\uFEFF5,5\r\n5,5\r\n",
            files.text(files.openDocument("spreadsheet", table), FileFormat.Ods, FileFormat.Csv)
        )
    }
}
