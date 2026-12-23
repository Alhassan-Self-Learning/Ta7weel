package com.ta7weel.engine.office

/** The text of slides and of the diagrams in Word files, which both programs store in the same way. */
internal class DrawingText(private val archive: OfficeArchive) {
    /** Counts the lists of one text box. */
    class Lists {
        private val counters = arrayOfNulls<Int>(LEVELS)
        private val kinds = arrayOfNulls<String>(LEVELS)

        fun mark(level: Int, kind: String?, start: Int): Mark? {
            for (deeper in level + 1 until LEVELS) counters[deeper] = null
            if (kind == null || kind == BULLET) {
                counters[level] = null
                return if (kind == null && level == 0) null else Mark(level, if (kind == null) "" else "•")
            }
            val number = counters[level]?.takeIf { kinds[level] == kind }?.plus(1) ?: start
            counters[level] = number
            kinds[level] = kind
            val sign = when {
                kind.startsWith("alphaLc") -> Numbers.letters(number)
                kind.startsWith("alphaUc") -> Numbers.letters(number).uppercase()
                kind.startsWith("romanLc") -> Numbers.lowerRoman(number)
                kind.startsWith("romanUc") -> Numbers.upperRoman(number)
                kind.startsWith("arabic1") -> Numbers.arabicLetters(number)
                kind.startsWith("arabic2") -> Numbers.abjad(number)
                else -> number.toString()
            }
            return Mark(
                level,
                when {
                    kind.endsWith("ParenBoth") -> "($sign)"
                    kind.endsWith("ParenR") -> "$sign)"
                    kind.endsWith("Period") -> "$sign."
                    kind.endsWith("Minus") -> "$sign-"
                    else -> sign
                }
            )
        }
    }

    /** The current element is a paragraph. */
    fun paragraph(xml: XmlPart, relations: Map<String, Relation>, lists: Lists, heading: Int = 0): Block.Paragraph {
        val runs = mutableListOf<Run>()
        var level = 0
        var kind: String? = null
        var start = 1
        var isRightToLeft = false
        xml.read { name ->
            when (name) {
                "pPr" -> {
                    level = xml.attribute("lvl")?.toIntOrNull()?.coerceIn(0, LEVELS - 1) ?: 0
                    isRightToLeft = xml.attribute("rtl") in setOf("1", "true")
                    xml.read {
                        when (it) {
                            "buChar", "buBlip" -> kind = BULLET

                            "buAutoNum" -> {
                                kind = xml.attribute("type") ?: "arabicPeriod"
                                start = xml.attribute("startAt")?.toIntOrNull() ?: 1
                            }
                        }
                    }
                }

                // A field shows its last result as text.
                "r", "fld" -> run(xml, relations, runs)

                "br" -> runs += Run("\n")

                // A formula, inside of a wrapper that old programs skip.
                "AlternateContent", "m" -> runs += Run(formulaText(xml))
            }
        }
        val text = runs.joined()
        // An empty line in a list has no number.
        val mark = if (heading > 0 || text.all { it.text.isBlank() }) null else lists.mark(level, kind, start)
        return Block.Paragraph(text, heading, mark, isRightToLeft)
    }

    private fun run(xml: XmlPart, relations: Map<String, Relation>, runs: MutableList<Run>) {
        var look = Run("")
        xml.read { name ->
            when (name) {
                "rPr" -> {
                    look = look.copy(bold = xml.isSet("b"), italic = xml.isSet("i"))
                    xml.read {
                        if (it == "hlinkClick") {
                            val address = relations[xml.relationId()]?.takeIf(Relation::isOutside)?.target
                            look = look.copy(link = address?.asLink())
                        }
                    }
                }

                "t" -> runs += look.copy(text = Symbols.clean(xml.text()).replace('\n', ' '))
            }
        }
    }

    private fun XmlPart.isSet(name: String) = attribute(name) in setOf("1", "true")

    private fun formulaText(xml: XmlPart): String = StringBuilder().also { addFormula(xml, it) }.toString()

    private fun addFormula(xml: XmlPart, all: StringBuilder) {
        xml.read { name ->
            when (name) {
                "Fallback" -> Unit
                "t" -> all.append(xml.text())
                else -> addFormula(xml, all)
            }
        }
    }

    /** The text of a diagram lies in a part of its own. The current element is its `relIds`. */
    fun diagram(xml: XmlPart, relations: Map<String, Relation>): List<Block.Paragraph> {
        val part = relations[xml.relationId("dm")]?.takeUnless { it.isOutside }?.target ?: return emptyList()
        val found = mutableListOf<Block.Paragraph>()
        val inside = archive.relations(part)
        archive.read(part) { data -> collect(data, inside, found) }
        return found
    }

    private fun collect(xml: XmlPart, relations: Map<String, Relation>, found: MutableList<Block.Paragraph>) {
        xml.read { name ->
            if (name == "p") {
                paragraph(xml, relations, Lists()).takeUnless { it.isBlank }?.let(found::add)
            } else {
                collect(xml, relations, found)
            }
        }
    }

    private companion object {
        const val LEVELS = 9
        const val BULLET = "bullet"
    }
}
