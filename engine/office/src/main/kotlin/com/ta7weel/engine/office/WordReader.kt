package com.ta7weel.engine.office

/**
 * Reads the text of a DOCX file, as someone sees it who opens the file: with the changes that were suggested, and
 * without deleted text, hidden text and comments.
 */
internal class WordReader(private val archive: OfficeArchive, private val add: (Block) -> Unit) {
    private val main = archive.mainPart("word/document.xml")
    private val mainRelations = archive.relations(main)
    private val styles = WordStyles(archive, partOf("styles"))
    private val numbering = WordNumbering(archive, partOf("numbering"), styles)
    private val drawings = DrawingText(archive)

    /** The parts of the notes, and which of them the text has asked for, in this order. */
    private val notes = mutableListOf<Pair<String, String>>()
    private var relations = mainRelations

    private fun partOf(type: String) = mainRelations.values.find { it.type == type && !it.isOutside }?.target

    fun read(onShare: (Float) -> Unit) {
        archive.require(main, onShare = onShare) { xml ->
            xml.read { if (it == "body") blocks(xml, add) }
        }
        writeNotes()
    }

    private fun blocks(xml: XmlPart, add: (Block) -> Unit): Unit = xml.read { block(it, xml, add) }

    private fun block(name: String, xml: XmlPart, add: (Block) -> Unit) {
        when (name) {
            "p" -> paragraph(xml, add)
            "tbl" -> table(xml)?.let(add)
            in unseen -> Unit
            "AlternateContent" -> firstChoice(xml) { blocks(xml, add) }
            else -> blocks(xml, add)
        }
    }

    /** The same content for new and for old programs. Taking both would double it. */
    private fun firstChoice(xml: XmlPart, take: () -> Unit) {
        var isTaken = false
        xml.read {
            if (!isTaken && (it == "Choice" || it == "Fallback")) {
                isTaken = true
                take()
            }
        }
    }

    private fun paragraph(xml: XmlPart, add: (Block) -> Unit) {
        var look = ParagraphLook()
        val inline = Inline()
        val plain = Run("")
        xml.read { if (it == "pPr") look = ParagraphLook.read(xml) else inline(it, xml, inline, plain) }
        val runs = inline.runs.joined()
        if (!look.isDeleted || runs.any { it.text.isNotBlank() }) {
            val outline = look.outline ?: styles.find(look.style) { it.outline }
            add(
                Block.Paragraph(
                    runs,
                    heading = if (outline != null && outline >= 0) outline + 1 else 0,
                    mark = numbering.next(look),
                    isRightToLeft = look.isRightToLeft ?: styles.find(look.style) { it.isRightToLeft } ?: false
                )
            )
        }
        inline.after.forEach(add)
    }

    private fun inline(name: String, xml: XmlPart, out: Inline, look: Run) {
        fun inside(newLook: Run = look) = xml.read { inline(it, xml, out, newLook) }
        when (name) {
            "r" -> run(xml, out, look)

            "hyperlink" -> {
                val address = relations[xml.relationId()]?.takeIf(Relation::isOutside)?.target
                inside(look.copy(link = address?.asLink() ?: look.link))
            }

            "txbxContent" -> blocks(xml) { out.after += it }

            "relIds" -> out.after += drawings.diagram(xml, relations)

            "AlternateContent" -> firstChoice(xml) { inside() }

            // Formulas, with signs for what their looks say.
            "num" -> grouped(xml, out, look, "")

            "den" -> grouped(xml, out, look, "/")

            "sup" -> grouped(xml, out, look, "^")

            "sub" -> grouped(xml, out, look, "_")

            "t" -> out.add(textOf(xml), look)

            in unseen -> Unit

            else -> inside()
        }
    }

    private fun grouped(xml: XmlPart, out: Inline, look: Run, sign: String) {
        val part = Inline()
        xml.read { inline(it, xml, part, look) }
        val text = part.runs.joinToString("") { it.text }
        if (text.isNotEmpty()) out.add(sign + if (text.length > 1) "($text)" else text, look)
    }

    private fun run(xml: XmlPart, out: Inline, outer: Run) {
        var look = outer
        var isHidden = false
        xml.read { name ->
            if (name == "rPr") {
                val own = RunLook.read(xml)
                look = outer.copy(
                    bold = own.bold ?: styles.find(own.style) { it.bold } ?: false,
                    italic = own.italic ?: styles.find(own.style) { it.italic } ?: false
                )
                isHidden = own.hidden ?: styles.find(own.style) { it.hidden } ?: false
                return@read
            }
            if (isHidden) return@read
            when (name) {
                "tab", "ptab" -> out.add("\t", look)
                "br", "cr" -> out.add("\n", look)
                "noBreakHyphen" -> out.add("-", look)
                "sym" -> out.add(Symbols.show(xml.attribute("font"), xml.attribute("char")), look)
                "footnoteReference", "endnoteReference" -> note(xml, name.removeSuffix("Reference") + "s", out, look)
                else -> inline(name, xml, out, look)
            }
        }
    }

    private fun note(xml: XmlPart, part: String, out: Inline, look: Run) {
        val id = xml.attribute("id") ?: return
        notes += part to id
        out.add("[${notes.size}]", look)
    }

    /** Spaces at the ends count only when the file says so. A line end in the file is a space in the text. */
    private fun textOf(xml: XmlPart): String {
        val isExact = xml.attribute("space") == "preserve"
        val text = Symbols.clean(xml.text()).replace('\n', ' ')
        return if (isExact) text else text.trim(' ', '\t')
    }

    private fun table(xml: XmlPart): Block.Table? {
        val rows = mutableListOf<List<Draft>>()
        rowsOf(xml, rows)
        val grid = rows.map { row -> row.flatMap { draft -> List(draft.columns) { if (it == 0) draft else null } } }
        val result = grid.mapIndexed { index, row ->
            row.mapIndexed { column, draft ->
                // A cell that goes on from nothing is a fault in the file, and keeps its text.
                val above = grid.getOrNull(index - 1)?.getOrNull(column)
                if (draft == null || (draft.goesOn && above != null)) return@mapIndexed null
                var height = 1
                while (grid.getOrNull(index + height)?.getOrNull(column)?.goesOn == true) height++
                Cell(draft.blocks, draft.columns, height)
            }
        }
        return Block.Table(result).takeIf { result.isNotEmpty() }
    }

    /** [goesOn] when the cell belongs to the one above it. */
    private class Draft(val blocks: List<Block>, val columns: Int, val goesOn: Boolean)

    private fun rowsOf(xml: XmlPart, rows: MutableList<List<Draft>>): Unit = xml.read { name ->
        when (name) {
            "tr" -> {
                val row = mutableListOf<Draft>()
                if (!cellsOf(xml, row) && row.isNotEmpty()) rows += row
            }

            in unseen -> Unit

            else -> rowsOf(xml, rows)
        }
    }

    /** True when the row was deleted and nobody has accepted that yet. */
    private fun cellsOf(xml: XmlPart, row: MutableList<Draft>): Boolean {
        var isDeleted = false
        xml.read { name ->
            when (name) {
                "trPr" -> xml.read {
                    when (it) {
                        "del" -> isDeleted = true

                        "gridBefore" -> {
                            val columns = xml.attribute("val")?.toIntOrNull()?.coerceIn(0, MOST_COLUMNS) ?: 0
                            if (columns > 0) row += Draft(emptyList(), columns, goesOn = false)
                        }
                    }
                }

                "tc" -> row += cell(xml)

                in unseen -> Unit

                else -> cellsOf(xml, row)
            }
        }
        return isDeleted
    }

    private fun cell(xml: XmlPart): Draft {
        val blocks = mutableListOf<Block>()
        var columns = 1
        var goesOn = false
        xml.read { name ->
            if (name == "tcPr") {
                xml.read {
                    when (it) {
                        "gridSpan" -> columns = xml.attribute("val")?.toIntOrNull()?.coerceIn(1, MOST_COLUMNS) ?: 1
                        "vMerge" -> goesOn = xml.attribute("val") != "restart"
                    }
                }
            } else {
                block(name, xml) { blocks += it }
            }
        }
        return Draft(blocks, columns, goesOn)
    }

    /** All notes come at the end, because plain text has no pages. */
    private fun writeNotes() {
        // Notes inside of notes do not exist.
        val asked = notes.toList()
        val wanted = asked.toSet()
        val texts = mutableMapOf<Pair<String, String>, List<Block>>()
        for (kind in asked.map { it.first }.distinct()) {
            val part = partOf(kind) ?: continue
            relations = archive.relations(part)
            archive.read(part) { xml ->
                xml.read {
                    val key = kind to xml.attribute("id").orEmpty()
                    if (key in wanted) texts[key] = mutableListOf<Block>().also { all -> blocks(xml, all::add) }
                }
            }
        }
        writeNotes(asked.map { texts[it].orEmpty() }, add)
    }

    private companion object {
        const val MOST_COLUMNS = 63

        /** Settings, and what someone who opens the file does not see. */
        val unseen = setOf(
            "sectPr", "tblPr", "tblGrid", "tblPrEx", "sdtPr", "sdtEndPr", "customXmlPr", "smartTagPr", "rubyPr", "rt",
            "del", "moveFrom", "delText", "instrText", "delInstrText", "rPr", "pPr", "fldData", "ffData"
        )
    }
}

/** Signs that Word takes from fonts made of pictures. Only those that carry a meaning in a text. */
internal object Symbols {
    private val pictures = mapOf(
        0x6F to "☐", 0xA8 to "☐", 0xFE to "☑", 0xFD to "☒", 0xFC to "✓", 0xFB to "✗",
        0xA7 to "▪", 0xD8 to "➢", 0xE0 to "→", 0xDF to "←", 0x4A to "☺"
    )
    private val signs = mapOf(
        0xB7 to "•", 0xB0 to "°", 0xB1 to "±", 0xB4 to "×", 0xB8 to "÷", 0xA3 to "≤", 0xB3 to "≥", 0xB9 to "≠",
        0xBB to "≈", 0xA5 to "∞", 0xD6 to "√", 0xE5 to "∑", 0xDE to "⇒", 0xAE to "→", 0xAC to "←",
        0x61 to "α", 0x62 to "β", 0x67 to "γ", 0x64 to "δ", 0x6C to "λ", 0x6D to "μ", 0x70 to "π", 0x71 to "θ",
        0x73 to "σ", 0x77 to "ω", 0x44 to "Δ", 0x53 to "Σ", 0x57 to "Ω"
    )

    /** Some programs write the numbers of these signs right into the text. Without its font, one is only a box. */
    fun clean(text: String): String = if (text.none { it in OWN }) {
        text
    } else {
        text.map { if (it in OWN) pictures[it.code - 0xF000].orEmpty() else it.toString() }.joinToString("")
    }

    private val OWN = '\uF020'..'\uF0FF'

    fun show(font: String?, code: String?): String {
        val number = code?.toIntOrNull(16) ?: return ""
        // Fonts of this kind also use the numbers without the F0 in front.
        val place = if (number in 0xF000..0xF0FF) number - 0xF000 else number
        return when {
            font == "Symbol" -> signs[place].orEmpty()
            font.orEmpty().startsWith("Wingdings") -> pictures[place].orEmpty()
            number in 0x20..0xD7FF || number in 0xF900..0xFFFD -> number.toChar().toString()
            else -> ""
        }
    }
}
