package com.ta7weel.engine.office

import com.ta7weel.testing.RandomTexts
import com.ta7weel.testing.RandomTexts.oneIn
import com.ta7weel.testing.RandomTexts.pick
import kotlin.random.Random

/**
 * One part of a real document, cut into its tags. It can be written again with elements missing, doubled, renamed, or
 * taken from other places. That gets much further into a reader than wrong bytes, which mostly end at the XML parser.
 */
internal class ShuffledXml(val whole: String) {
    private val pieces = piece.findAll(whole).map { it.value }.toList()

    /** For each tag that opens an element, the place of the one that closes it. */
    private val ends = IntArray(pieces.size) { -1 }
    private val elements: List<Int>
    private val values = value.findAll(whole).map { it.groupValues[1] }.toList()

    init {
        val open = ArrayDeque<Int>()
        pieces.forEachIndexed { index, piece ->
            when {
                piece.startsWith("</") -> open.removeLastOrNull()?.let { ends[it] = index }
                piece.startsWith("<?") || piece.startsWith("<!") || !piece.startsWith("<") -> Unit
                piece.endsWith("/>") -> ends[index] = index
                else -> open.addLast(index)
            }
        }
        elements = pieces.indices.filter { ends[it] > 0 }.drop(1)
    }

    fun write(random: Random): String {
        if (elements.isEmpty()) return whole
        if (random.oneIn(8)) return RandomTexts.changed(whole, random, 5)
        val changes = List(random.nextInt(1, 7)) { random.pick(elements) to random.nextInt(9) }.toMap()
        // Real documents are long, and most of their paragraphs are alike.
        val left = if (elements.size > MANY) List(elements.size / 15) { random.pick(elements) }.toSet() else emptySet()
        val out = StringBuilder(whole.length)
        write(0, pieces.lastIndex, changes, left, random, out, 0)
        return out.toString()
    }

    private fun write(
        from: Int,
        to: Int,
        changes: Map<Int, Int>,
        left: Set<Int>,
        random: Random,
        out: StringBuilder,
        depth: Int
    ) {
        var index = from
        while (index <= to) {
            val change = changes[index]
            val end = ends[index]
            if (change == null) {
                if (index in left) index = end else out.append(pieces[index])
                index++
                continue
            }
            val rest = if (depth < DEEPEST) changes - index else emptyMap()
            when (change) {
                0 -> Unit

                1 -> repeat(random.nextInt(2, 5)) { write(index, end, rest, left, random, out, depth + 1) }

                2 -> random.pick(elements).let { write(it, ends[it], rest - it, left, random, out, depth + 1) }

                3 -> repeat(random.pick(depths)) {
                    out.append(pieces[index].removeSuffix("/>").removeSuffix(">") + ">")
                }

                4 -> out.append(RandomTexts.any(random, 8))

                5, 6 -> {
                    out.append(value.replace(pieces[index]) { "=\"" + strange(random) + "\"" })
                    write(index + 1, end, rest, left, random, out, depth + 1)
                }

                else -> renamed(index, end, random.pick(names), random, out) {
                    write(index + 1, end - 1, rest, left, random, out, depth + 1)
                }
            }
            index = end + 1
        }
    }

    private fun renamed(from: Int, to: Int, name: String, random: Random, out: StringBuilder, inside: () -> Unit) {
        val old = tagName.find(pieces[from])?.value?.drop(1).orEmpty()
        val new = if (':' in old) old.substringBefore(':') + ":" + name else name
        val rest = pieces[from].drop(old.length + 1).removeSuffix(">").removeSuffix("/")
        val more = if (random.oneIn(2)) " val=\"" + strange(random) + "\"" else ""
        out.append("<$new$rest$more>")
        if (to > from) inside()
        out.append("</$new>")
    }

    private fun strange(random: Random) = if (random.oneIn(2) && values.isNotEmpty()) {
        random.pick(values)
    } else {
        random.pick(strangeValues)
    }

    private companion object {
        const val MANY = 300
        const val DEEPEST = 6
        val depths = listOf(1, 2, 60, 300)
        val piece = Regex("<[^>]*>|[^<]+")
        val value = Regex("=\"([^\"]*)\"")
        val tagName = Regex("<[^\\s/>]+")
        val strangeValues = listOf(
            "", " ", "-1", "0", "1", "2", "9", "10", "63", "1000", "1048576", "2147483647", "-2147483648", "4294967296",
            "99999999999999999999", "1e999", "-1E-400", "NaN", "Infinity", "0.5", "true", "false", "none", "bullet",
            "%1.%2.%9",
            "%10", "upperRoman", "arabicAbjad", "arabicAlpha", "yyyy-mm-dd hh:mm", "[h]:mm:ss", "[", "\\", "0%",
            "0000", "@",
            "../../../etc/passwd", "/", ".", "//", "word/document.xml", "https://example.org", "javascript:alert(1)",
            "mailto:", "restart", "External", "A1", "XFD1048576", "XFE1", "ZZZZZZZ9999999999", "PT25H61M61S",
            "P999999999D",
            "2026-02-30", "+999999999-12-31", "F0A7", "FFFFFFFF", "Symbol", "Wingdings", "s", "b", "e", "str",
            "inlineStr",
            "d", "date", "time", "percentage", "_x0000_", "_xD83D_", "\uD83D", "اثنان"
        )

        /** What the readers know, and also what they skip. */
        val names = listOf(
            "p", "r", "t", "tbl", "tr", "tc", "tcPr", "gridSpan", "vMerge", "gridBefore", "del", "ins", "moveFrom",
            "hyperlink", "AlternateContent", "Choice", "Fallback", "txbxContent", "relIds", "num", "den", "sup", "sub",
            "footnoteReference", "endnoteReference", "sym", "tab", "br", "numPr", "ilvl", "numId", "pStyle",
            "outlineLvl",
            "lvl", "lvlText", "numFmt", "start", "lvlRestart", "abstractNum", "numStyleLink", "basedOn", "style", "sdt",
            "body", "sp", "graphicFrame", "graphic", "grpSp", "txBody", "fld", "buAutoNum", "pPr", "rPr", "ph",
            "sldId", "sld",
            "h", "list", "list-item", "list-header", "table", "table-row", "table-cell", "covered-table-cell",
            "section",
            "span", "a", "note", "note-body", "s", "line-break", "object", "tracked-changes", "math", "mfrac", "msqrt",
            "row", "c", "v", "f", "is", "si", "rPh", "sheet", "sheetData", "mergeCell", "cellXfs", "xf", "numFmts",
            "Relationship", "file-entry", "encryption-data", "text-properties", "list-level-style-number"
        )
    }
}
