package com.ta7weel.engine.office

import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.ErrorCode
import java.util.TreeMap

/** Hears about the tables of a file, one after the other. */
internal interface SheetTarget {
    /** What follows belongs to a new table. */
    fun begin(name: String)

    /** Rows come in their order, and count from zero. Rows and cells without text at the end are left out. */
    fun row(row: Int, values: List<String>)
}

internal const val MOST_ROWS = 1_048_576
internal const val MOST_COLUMNS = 16_384

/**
 * Reads the values of an XLSX file as they were last calculated. Hidden sheets are left out, and hidden rows and columns
 * are not: a filter hides rows, and nobody expects them to be missing.
 */
internal class XlsxReader(
    private val archive: OfficeArchive,
    private val target: SheetTarget,
    private val checkStop: () -> Unit
) {
    private val main = archive.mainPart("xl/workbook.xml")
    private val relations = archive.relations(main)
    private val strings = mutableListOf<String>()
    private val kinds = mutableListOf<CellKind>()
    private var is1904 = false

    fun read(onShare: (Float) -> Unit) {
        val sheets = mutableListOf<Pair<String, String>>()
        archive.require(main) { xml ->
            xml.read { name ->
                when (name) {
                    "workbookPr" -> is1904 = xml.attribute("date1904") in setOf("1", "true")

                    "sheets" -> xml.read {
                        // A sheet can also be only a chart.
                        val relation = relations[xml.relationId()]
                        val isSeen = xml.attribute("state") in setOf(null, "visible")
                        if (isSeen && relation?.type == "worksheet" && !relation.isOutside) {
                            sheets += xml.attribute("name").orEmpty() to relation.target
                        }
                    }
                }
            }
        }
        relations.values.find { it.type == "styles" }?.let { readKinds(it.target) }
        relations.values.find { it.type == "sharedStrings" }?.let { shared ->
            archive.read(shared.target) { xml -> xml.read { if (it == "si") strings += stringOf(xml) } }
        }
        sheets.forEachIndexed { index, (name, part) ->
            checkStop()
            target.begin(name)
            archive.read(part, isTable = true, onShare = { onShare((index + it) / sheets.size) }) { xml ->
                xml.read { if (it == "sheetData") rows(xml) }
            }
        }
    }

    private fun readKinds(part: String) {
        val own = mutableMapOf<Int, CellKind>()
        archive.read(part) { xml ->
            xml.read { name ->
                when (name) {
                    "numFmts" -> xml.read {
                        val id = xml.attribute("numFmtId")?.toIntOrNull()
                        if (id != null) own[id] = CellKind.of(xml.attribute("formatCode").orEmpty())
                    }

                    "cellXfs" -> xml.read {
                        val id = xml.attribute("numFmtId")?.toIntOrNull() ?: 0
                        kinds += own[id] ?: CellKind.ofBuiltIn(id)
                    }
                }
            }
        }
    }

    /** Text with several looks lies in pieces. How a Japanese word is spoken is not part of it. */
    private fun stringOf(xml: XmlPart): String {
        val text = StringBuilder()
        xml.read { name ->
            when (name) {
                "t" -> text.append(xml.text())
                "r" -> xml.read { if (it == "t") text.append(xml.text()) }
            }
        }
        return escaped.replace(text) { found ->
            // Signs that XML does not allow. The end of a line is the only one worth keeping.
            when (val code = found.groupValues[1].toInt(16)) {
                0x0D -> ""
                in 0x00..0x08, 0x0B, 0x0C, in 0x0E..0x1F -> ""
                in 0xD800..0xDFFF -> ""
                else -> code.toChar().toString()
            }
        }
    }

    private fun rows(xml: XmlPart) {
        var row = -1
        xml.read { name ->
            if (name != "row") return@read
            row = maxOf(row + 1, (xml.attribute("r")?.toIntOrNull() ?: 0) - 1)
            if (row >= MOST_ROWS) throw FileProblem(ErrorCode.DamagedFile, "A sheet has too many rows")
            val cells = TreeMap<Int, String>()
            var column = -1
            xml.read { cell ->
                if (cell != "c") return@read
                column = xml.attribute("r")?.let(::columnOf) ?: (column + 1)
                if (column >= MOST_COLUMNS) throw FileProblem(ErrorCode.DamagedFile, "A sheet has too many columns")
                val value = valueOf(xml)
                if (value.isNotEmpty()) cells[column] = value
            }
            if (cells.isNotEmpty()) target.row(row, List(cells.lastKey() + 1) { cells[it].orEmpty() })
        }
    }

    private fun columnOf(place: String): Int? {
        val letters = place.trimStart('$').takeWhile { it in 'A'..'Z' || it in 'a'..'z' }
        if (letters.isEmpty() || letters.length > 3) return null
        return letters.uppercase().fold(0) { all, letter -> all * 26 + (letter - 'A' + 1) } - 1
    }

    private fun valueOf(xml: XmlPart): String {
        val type = xml.attribute("t") ?: "n"
        val kind = xml.attribute("s")?.toIntOrNull()?.let(kinds::getOrNull) ?: CellKind.Number
        var value: String? = null
        var formula: String? = null
        xml.read { name ->
            when (name) {
                "v" -> value = xml.text()
                "is" -> value = stringOf(xml)
                "f" -> formula = xml.text()
            }
        }
        val found = value
        return when {
            // Excel writes the result of every formula. Some other programs do not, and an empty cell would hide that.
            found.isNullOrEmpty() && type != "str" && formula != null -> {
                if (formula.isNullOrBlank()) NO_RESULT else "=$formula"
            }

            // Some programs leave the place of an empty text empty.
            found.isNullOrBlank() && type != "str" -> ""

            found == null -> ""

            else -> when (type) {
                "s" -> found.trim().toIntOrNull()?.let(strings::getOrNull)
                    ?: throw FileProblem(ErrorCode.DamagedFile, "A text of a sheet is missing")

                "b" -> if (found.trim() == "1") "TRUE" else "FALSE"

                "d" -> CellValues.isoDate(found)

                "n" -> CellValues.show(found, kind, is1904)

                else -> found
            }
        }
    }

    private companion object {
        val escaped = Regex("_x([0-9A-Fa-f]{4})_")

        /** The same sign that Excel uses for a value that is not there. */
        const val NO_RESULT = "#N/A"
    }
}

/** Reads the values of an ODS file, by the same rules as [XlsxReader]. */
internal class OdsReader(
    private val archive: OfficeArchive,
    private val target: SheetTarget,
    private val checkStop: () -> Unit
) {
    private val styles = OdfStyles()
    private var row = 0

    fun read(onShare: (Float) -> Unit) = archive.require("content.xml", isTable = true, onShare = onShare) { xml ->
        xml.read { name ->
            when (name) {
                "automatic-styles" -> styles.read(xml)

                "body" -> xml.read { body ->
                    if (body == "spreadsheet") {
                        xml.read { if (it == "table" && !styles.isTableHidden(xml.attribute("style-name"))) table(xml) }
                    }
                }
            }
        }
    }

    private fun table(xml: XmlPart) {
        checkStop()
        row = 0
        target.begin(xml.attribute("name").orEmpty())
        rows(xml)
    }

    private fun rows(xml: XmlPart): Unit = xml.read { name ->
        when (name) {
            "table-row" -> row(xml)
            "table-header-rows", "table-rows", "table-row-group" -> rows(xml)
        }
    }

    private fun row(xml: XmlPart) {
        val times = xml.repeated("number-rows-repeated")
        val values = mutableListOf<String>()
        // Most rows end with thousands of empty cells, which are counted and not kept.
        var empty = 0
        xml.read { name ->
            if (name != "table-cell" && name != "covered-table-cell") return@read
            val again = xml.repeated("number-columns-repeated")
            val value = if (name == "table-cell") valueOf(xml) else ""
            if (value.isEmpty()) {
                empty += again
            } else {
                if (values.size + empty + again > MOST_COLUMNS) {
                    throw FileProblem(ErrorCode.DamagedFile, "A sheet has too many columns")
                }
                repeat(empty) { values += "" }
                empty = 0
                repeat(again) { values += value }
            }
        }
        if (values.isNotEmpty()) {
            if (row + times > MOST_ROWS) throw FileProblem(ErrorCode.DamagedFile, "A sheet has too many rows")
            repeat(times) { target.row(row + it, values) }
        }
        row = (row.toLong() + times).coerceAtMost(MOST_ROWS.toLong()).toInt()
    }

    private fun valueOf(xml: XmlPart): String {
        fun office(name: String) = xml.attribute(name, OFFICE)
        val type = office("value-type")
        val value = office("value").orEmpty()
        val special = when (type) {
            "percentage" -> CellValues.show(value, CellKind.Percent)
            "date" -> office("date-value")?.let(CellValues::isoDate)
            "time" -> office("time-value")?.let(CellValues::isoTime)
            "boolean" -> if (office("boolean-value") == "true") "TRUE" else "FALSE"
            else -> null
        }
        val text = office("string-value")
        val shown = shownIn(xml)
        return when {
            special != null -> special

            // Such as a postal code, where the zeros in front count.
            type == "float" && shown.length > 1 && shown[0] == '0' && shown.all { it in '0'..'9' } -> shown

            type == "float" || type == "currency" -> CellValues.number(value)

            else -> shown.ifEmpty { text.orEmpty() }
        }
    }

    /** The text of the cell itself. A comment or a picture on it has text as well. */
    private fun shownIn(xml: XmlPart): String {
        val lines = mutableListOf<String>()
        xml.read { name ->
            if (name == "p") {
                val line = OdfInline()
                collect(xml, line)
                lines += line.runs().joinToString("") { it.text }
            }
        }
        return lines.joinToString("\n")
    }

    private fun collect(xml: XmlPart, line: OdfInline) {
        val plain = Run("")
        xml.read(onText = { line.text(it, plain) }) { name ->
            when (name) {
                "s" -> line.exactly(" ".repeat(xml.attribute("c")?.toIntOrNull()?.coerceIn(1, 1000) ?: 1), plain)
                "tab" -> line.exactly("\t", plain)
                "line-break" -> line.exactly("\n", plain)
                "annotation" -> Unit
                else -> collect(xml, line)
            }
        }
    }

    private companion object {
        /** LibreOffice adds attributes of its own with the same names. */
        const val OFFICE = "opendocument:xmlns:office"
    }
}
