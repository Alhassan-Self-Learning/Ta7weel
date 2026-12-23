package com.ta7weel.engine.office

/** The styles of an OpenDocument file, which lie in two of its parts. */
internal class OdfStyles {
    private class Style(
        val parent: String?,
        val bold: Boolean?,
        val italic: Boolean?,
        val hidden: Boolean?,
        val isRightToLeft: Boolean?
    )

    /** [format] is empty for a level without numbers, and null for one with bullets. */
    class Level(val format: String?, val before: String, val after: String, val shown: Int, val start: Int)

    private val styles = mutableMapOf<String, Style>()
    private val lists = mutableMapOf<String, Map<Int, Level>>()
    private val hiddenTables = mutableSetOf<String>()

    /** The current element holds styles. */
    fun read(xml: XmlPart): Unit = xml.read { name ->
        when (name) {
            "style" -> readStyle(xml)
            "list-style" -> lists[xml.attribute("name").orEmpty()] = levels(xml)
            "outline-style" -> lists[HEADINGS] = levels(xml)
        }
    }

    private fun readStyle(xml: XmlPart) {
        val name = xml.attribute("name") ?: return
        val family = xml.attribute("family").orEmpty()
        val parent = xml.attribute("parent-style-name")
        var isRightToLeft: Boolean? = null
        var bold: Boolean? = null
        var italic: Boolean? = null
        var hidden: Boolean? = null
        xml.read { part ->
            when (part) {
                "text-properties" -> {
                    bold = xml.attribute("font-weight")?.let { it == "bold" || (it.toIntOrNull() ?: 0) >= 600 }
                    italic = xml.attribute("font-style")?.let { it != "normal" }
                    hidden = xml.attribute("display")?.let { it == "none" }
                }

                "paragraph-properties" -> isRightToLeft = xml.attribute("writing-mode")?.startsWith("rl")

                "table-properties" -> if (xml.attribute("display") == "false") hiddenTables += name
            }
        }
        styles["$family/$name"] = Style(parent, bold, italic, hidden, isRightToLeft)
    }

    private fun levels(xml: XmlPart): Map<Int, Level> {
        val levels = mutableMapOf<Int, Level>()
        xml.read { kind ->
            val place = xml.attribute("level")?.toIntOrNull()?.minus(1) ?: return@read
            if (!kind.contains("level-style")) return@read
            levels[place] = Level(
                format = if (kind.endsWith("bullet") ||
                    kind.endsWith("image")
                ) {
                    null
                } else {
                    xml.attribute("num-format").orEmpty()
                },
                before = xml.attribute("num-prefix").orEmpty(),
                after = xml.attribute("num-suffix").orEmpty(),
                shown = xml.attribute("display-levels")?.toIntOrNull() ?: 1,
                start = xml.attribute("start-value")?.toIntOrNull() ?: 1
            )
        }
        return levels
    }

    private fun <T : Any> find(family: String, name: String?, value: (Style) -> T?): T? =
        generateSequence(name?.let { styles["$family/$it"] }) { style -> style.parent?.let { styles["$family/$it"] } }
            .take(MOST_STEPS).firstNotNullOfOrNull(value)

    fun isBold(family: String, name: String?) = find(family, name) { it.bold }
    fun isItalic(family: String, name: String?) = find(family, name) { it.italic }
    fun isHidden(family: String, name: String?) = find(family, name) { it.hidden } ?: false
    fun isRightToLeft(name: String?) = find("paragraph", name) { it.isRightToLeft } ?: false

    /** Every program calls the style of the title by the same name, in every language. */
    fun isTitle(name: String?) = generateSequence(name) { styles["paragraph/$it"]?.parent }.take(MOST_STEPS).any {
        it ==
            "Title"
    }
    fun isTableHidden(name: String?) = name in hiddenTables
    fun list(name: String?): Map<Int, Level> = lists[name].orEmpty()

    companion object {
        /** The numbers in front of headings. No list can have this name. */
        const val HEADINGS = "\u0000"
        private const val MOST_STEPS = 20
    }
}

/** Counts one list of an OpenDocument file. */
private class OdfCounter(private val levels: Map<Int, OdfStyles.Level>) {
    private val counters = mutableMapOf<Int, Int>()

    fun next(place: Int, start: Int?): Mark {
        val level = levels[place] ?: return Mark(place, "")
        if (level.format == null) return Mark(place, "•")
        counters[place] = start ?: counters[place]?.plus(1) ?: level.start
        counters.keys.removeAll { it > place }
        if (level.format.isEmpty()) return Mark(place, "")
        val first = (place - level.shown + 1).coerceIn(0, place)
        val numbers = (first..place).mapNotNull { at ->
            levels[at]?.format?.takeIf { it.isNotEmpty() }?.let { show(counters[at] ?: levels[at]?.start ?: 1, it) }
        }
        return Mark(place, (level.before + numbers.joinToString(".") + level.after).trim())
    }

    private fun show(number: Int, format: String) = when {
        format == "a" -> Numbers.letters(number)
        format == "A" -> Numbers.letters(number).uppercase()
        format == "i" -> Numbers.lowerRoman(number)
        format == "I" -> Numbers.upperRoman(number)
        format.startsWith("أ, ب, ت") -> Numbers.arabicLetters(number)
        format.startsWith("أ, ب, ج") -> Numbers.abjad(number)
        else -> number.toString()
    }
}

/** Reads the text of an ODT file, without deleted text, hidden text and comments. */
internal class OdtReader(private val archive: OfficeArchive, private val add: (Block) -> Unit) {
    private val styles = OdfStyles()
    private val headings by lazy { OdfCounter(styles.list(OdfStyles.HEADINGS)) }

    /** The last list of each style, for one that goes on after some other text. */
    private val lastLists = mutableMapOf<String, OdfCounter>()
    private val notes = mutableListOf<List<Block>>()
    private var cells = 0

    fun read(onShare: (Float) -> Unit) {
        archive.read("styles.xml") { xml -> xml.read { if (it.endsWith("styles")) styles.read(xml) } }
        archive.require("content.xml", onShare = onShare) { xml ->
            xml.read { name ->
                when (name) {
                    "automatic-styles" -> styles.read(xml)
                    "body" -> xml.read { if (it == "text") blocks(xml, add) }
                }
            }
        }
        writeNotes(notes.toList(), add)
    }

    private fun blocks(xml: XmlPart, add: (Block) -> Unit): Unit = xml.read { block(it, xml, add) }

    private fun block(name: String, xml: XmlPart, add: (Block) -> Unit) {
        when (name) {
            "h" -> {
                val level = xml.attribute("outline-level")?.toIntOrNull()?.coerceIn(1, 10) ?: 1
                val isListed = xml.attribute("is-list-header") != "true"
                val mark = if (isListed) headings.next(level - 1, null).takeIf { it.label.isNotEmpty() } else null
                paragraph(xml, add, heading = level, mark = mark)
            }

            "p" -> paragraph(xml, add)

            "list" -> list(xml, null, 0, add)

            "table" -> table(xml)?.let(add)

            "section" -> if (xml.attribute("display") != "none") blocks(xml, add)

            in unseen -> Unit

            else -> blocks(xml, add)
        }
    }

    private class Outer(val name: String, val counter: OdfCounter)

    private fun list(xml: XmlPart, outer: Outer?, level: Int, add: (Block) -> Unit) {
        val own = xml.attribute("style-name")
        val goesOn = xml.attribute("continue-numbering") == "true" || xml.attribute("continue-list") != null
        val current = when {
            outer != null && (own == null || own == outer.name) -> outer
            goesOn && own in lastLists -> Outer(own.orEmpty(), lastLists.getValue(own.orEmpty()))
            else -> Outer(own.orEmpty(), OdfCounter(styles.list(own)))
        }
        lastLists[current.name] = current.counter
        xml.read { item ->
            if (item != "list-item" && item != "list-header") return@read
            val start = xml.attribute("start-value")?.toIntOrNull()
            // Only the first paragraph has the number. A list directly inside has its own.
            var mark: Mark? = null
            var isFirst = item == "list-item"
            xml.read { name ->
                when (name) {
                    "list" -> list(xml, current, level + 1, add)

                    "p", "h" -> {
                        mark = if (isFirst) current.counter.next(level, start) else Mark(level, "")
                        isFirst = false
                        val heading = if (name == "h") xml.attribute("outline-level")?.toIntOrNull() ?: 1 else 0
                        paragraph(xml, add, heading.coerceIn(0, 10), mark)
                    }

                    else -> block(name, xml, add)
                }
            }
        }
    }

    private fun paragraph(xml: XmlPart, add: (Block) -> Unit, heading: Int = 0, mark: Mark? = null) {
        val style = xml.attribute("style-name")
        val inline = OdfInline()
        val size = if (heading == 0 && styles.isTitle(style)) 1 else heading
        val look = Run(
            "",
            bold = size == 0 && styles.isBold(PARAGRAPH, style) == true,
            italic = styles.isItalic(PARAGRAPH, style) == true
        )
        if (!styles.isHidden(PARAGRAPH, style)) inside(xml, inline, look)
        add(Block.Paragraph(inline.runs(), size, mark, styles.isRightToLeft(style)))
        inline.after.forEach(add)
    }

    private fun inside(xml: XmlPart, out: OdfInline, look: Run) {
        xml.read(onText = { out.text(it, look) }) { name ->
            when (name) {
                "s" -> out.exactly(" ".repeat(xml.attribute("c")?.toIntOrNull()?.coerceIn(1, MOST_SPACES) ?: 1), look)

                "tab" -> out.exactly("\t", look)

                "line-break" -> out.exactly("\n", look)

                "span" -> {
                    val style = xml.attribute("style-name")
                    if (!styles.isHidden(TEXT, style)) {
                        inside(
                            xml,
                            out,
                            look.copy(
                                bold = styles.isBold(TEXT, style) ?: look.bold,
                                italic = styles.isItalic(TEXT, style) ?: look.italic
                            )
                        )
                    }
                }

                "a" -> inside(xml, out, look.copy(link = xml.attribute("href")?.asLink()))

                "note" -> {
                    val blocks = mutableListOf<Block>()
                    xml.read { if (it == "note-body") blocks(xml, blocks::add) }
                    notes += blocks
                    out.exactly("[${notes.size}]", look)
                }

                "p", "h", "list", "table" -> block(name, xml) { out.after += it }

                "object" -> xml.attribute("href")?.let { formula(it, out, look) }

                in unseen -> Unit

                else -> inside(xml, out, look)
            }
        }
    }

    /** A formula lies in a part of its own. Other objects, such as charts, have no text to take. */
    private fun formula(address: String, out: OdfInline, look: Run) {
        archive.read("${address.removePrefix("./")}/content.xml") { xml ->
            if (xml.name == "math") out.exactly(Formulas.read(xml), look)
        }
    }

    private fun table(xml: XmlPart): Block.Table? {
        val rows = mutableListOf<List<Cell?>>()
        rows(xml, rows)
        return Block.Table(rows).takeIf { rows.isNotEmpty() }
    }

    private fun rows(xml: XmlPart, rows: MutableList<List<Cell?>>): Unit = xml.read { name ->
        when (name) {
            "table-row" -> {
                val times = xml.repeated("number-rows-repeated")
                val row = mutableListOf<Cell?>()
                xml.read { cell ->
                    when (cell) {
                        "table-cell" -> {
                            val again = xml.repeated("number-columns-repeated")
                            val columns =
                                xml.attribute("number-columns-spanned")?.toIntOrNull()?.coerceIn(1, MOST_SPAN) ?: 1
                            val height =
                                xml.attribute("number-rows-spanned")?.toIntOrNull()?.coerceIn(1, MOST_SPAN) ?: 1
                            val blocks = mutableListOf<Block>()
                            blocks(xml, blocks::add)
                            repeat(again) { row += Cell(blocks, columns, height) }
                        }

                        "covered-table-cell" -> repeat(xml.repeated("number-columns-repeated")) { row += null }
                    }
                    if (row.size > MOST_SPAN) throw tooManyCells()
                }
                cells += row.size * times
                if (cells > MOST_CELLS) throw tooManyCells()
                repeat(times) { rows += row }
            }

            in unseen -> Unit

            else -> rows(xml, rows)
        }
    }

    private companion object {
        const val PARAGRAPH = "paragraph"
        const val TEXT = "text"
        const val MOST_SPACES = 1000
        const val MOST_SPAN = 1000
        const val MOST_CELLS = 1_000_000

        val unseen = setOf(
            "tracked-changes", "annotation", "annotation-end", "forms", "ruby-text", "hidden-text", "hidden-paragraph",
            "sequence-decls", "variable-decls", "user-field-decls", "dde-connection-decls", "object-ole",
            "image", "title", "desc", "event-listeners", "table-of-content-source", "illustration-index-source",
            "table-index-source", "object-index-source", "user-index-source", "alphabetical-index-source",
            "bibliography-source", "table-columns", "table-column", "table-header-columns", "note-citation"
        )
    }
}

/** How often a row or a cell is there. It is at least once, and never more often than any program allows. */
internal fun XmlPart.repeated(name: String): Int = attribute(name)?.toIntOrNull()?.coerceIn(1, 1_048_576) ?: 1

/** Collects text with the rule of OpenDocument, by which several spaces and line ends in the file are one space. */
internal class OdfInline {
    private val runs = mutableListOf<Run>()
    val after = mutableListOf<Block>()
    private var endsWithSpace = true

    fun text(raw: String, look: Run) {
        val text = Symbols.clean(raw)
        val result = StringBuilder(text.length)
        for (character in text) {
            val isSpace = character == ' ' || character == '\n' || character == '\t' || character == '\r'
            if (!isSpace) {
                result.append(character)
            } else if (!endsWithSpace) {
                result.append(' ')
            }
            endsWithSpace = isSpace
        }
        if (result.isNotEmpty()) runs += look.copy(text = result.toString())
    }

    fun exactly(text: String, look: Run) {
        runs += look.copy(text = text)
        endsWithSpace = false
    }

    fun runs() = runs.joined()
}

/** The formulas of OpenDocument, which are MathML. */
private object Formulas {
    fun read(xml: XmlPart): String = parts(xml).joinToString("")

    private fun parts(xml: XmlPart): List<String> {
        val parts = mutableListOf<String>()
        xml.read { name ->
            when (name) {
                // The same formula once more, in the language of the program.
                "annotation", "annotation-xml" -> Unit

                "mi", "mn", "mo", "mtext" -> parts += xml.text().trim()

                "mfrac" -> parts += joined(parts(xml), "/")

                "msup" -> parts += joined(parts(xml), "^")

                "msub" -> parts += joined(parts(xml), "_")

                "msqrt" -> parts += "√(${parts(xml).joinToString("")})"

                else -> parts += parts(xml).joinToString("")
            }
        }
        return parts
    }

    private fun joined(parts: List<String>, sign: String) =
        parts.joinToString(sign) { if (it.length > 1) "($it)" else it }
}
