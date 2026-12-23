package com.ta7weel.engine.office

/** Counts the lists of a DOCX file. The numbers are nowhere in its text, and a contract without them is worth little. */
internal class WordNumbering(archive: OfficeArchive, part: String?, private val styles: WordStyles) {
    private class Level(val start: Int, val format: String, val text: String, val style: String?, val isPlain: Boolean)

    private class Kind(val levels: Map<Int, Level>, val otherStyle: String?)

    private class Numbered(val kind: String, val levels: Map<Int, Level>, val starts: Map<Int, Int>)

    private val kinds = mutableMapOf<String, Kind>()
    private val lists = mutableMapOf<String, Numbered>()
    private val counters = mutableMapOf<String, Array<Int?>>()
    private val begun = mutableSetOf<String>()

    init {
        if (part != null) {
            archive.read(part) { xml ->
                xml.read { name ->
                    when (name) {
                        "abstractNum" -> readKind(xml)
                        "num" -> readList(xml)
                    }
                }
            }
        }
    }

    private fun readKind(xml: XmlPart) {
        val id = xml.attribute("abstractNumId") ?: return
        val levels = mutableMapOf<Int, Level>()
        var otherStyle: String? = null
        xml.read { name ->
            when (name) {
                "lvl" -> readLevel(xml, levels)
                "numStyleLink" -> otherStyle = xml.attribute("val")
            }
        }
        kinds[id] = Kind(levels, otherStyle)
    }

    private fun readLevel(xml: XmlPart, levels: MutableMap<Int, Level>) {
        val place = xml.attribute("ilvl")?.toIntOrNull()?.takeIf { it in 0 until LEVELS } ?: return
        var start = 1
        var format = "decimal"
        var text = ""
        var style: String? = null
        var isPlain = false
        xml.read { name ->
            when (name) {
                "start" -> start = xml.attribute("val")?.toIntOrNull() ?: 1

                "numFmt" -> format = xml.attribute("val").orEmpty()

                // Newer formats come with an older one for programs that do not know them.
                "AlternateContent" -> xml.read { choice ->
                    if (choice == "Fallback") {
                        xml.read { if (it == "numFmt") format = xml.attribute("val").orEmpty() }
                    }
                }

                "lvlText" -> text = xml.attribute("val").orEmpty()

                "pStyle" -> style = xml.attribute("val")

                "isLgl" -> isPlain = xml.isOn()
            }
        }
        levels[place] = Level(start, format, text, style, isPlain)
    }

    private fun readList(xml: XmlPart) {
        val id = xml.attribute("numId") ?: return
        var kind = ""
        val levels = mutableMapOf<Int, Level>()
        val starts = mutableMapOf<Int, Int>()
        xml.read { name ->
            when (name) {
                "abstractNumId" -> kind = xml.attribute("val").orEmpty()

                "lvlOverride" -> {
                    val place = xml.attribute("ilvl")?.toIntOrNull()?.takeIf { it in 0 until LEVELS }
                    if (place != null) {
                        xml.read {
                            when (it) {
                                "startOverride" ->
                                    xml.attribute("val")?.toIntOrNull()?.let { start -> starts[place] = start }

                                "lvl" -> readLevel(xml, levels)
                            }
                        }
                    }
                }
            }
        }
        lists[id] = Numbered(kind, levels, starts)
    }

    /** Counts one further and returns what stands in front of the paragraph. Null when it is in no list. */
    fun next(look: ParagraphLook): Mark? {
        val id = look.numberId ?: styles.find(look.style) { it.numberId } ?: return null
        val list = lists[id] ?: return null
        val kindId = kindOf(list.kind)
        val levels = kinds[kindId]?.levels.orEmpty() + list.levels
        val place = look.level
            ?: levels.entries.find { it.value.style != null && it.value.style == look.style }?.key
            ?: styles.find(look.style) { it.level }
            ?: 0
        val level = levels[place] ?: return if (place in 0 until LEVELS) Mark(place, "") else null
        val counter = counters.getOrPut(kindId) { arrayOfNulls(LEVELS) }
        if (begun.add(id)) list.starts.keys.forEach { counter[it] = null }
        fun startOf(at: Int) = list.starts[at] ?: levels[at]?.start ?: 1
        counter[place] = counter[place]?.plus(1) ?: startOf(place)
        for (deeper in place + 1 until LEVELS) counter[deeper] = null
        val label = when (level.format) {
            "bullet" -> "•"

            else -> level.text.replace(places) { found ->
                val at = found.groupValues[1].toInt() - 1
                show(counter[at] ?: startOf(at), if (level.isPlain) "decimal" else levels[at]?.format.orEmpty())
            }
        }
        return Mark(place, label.trim())
    }

    private fun kindOf(id: String): String {
        val style = kinds[id]?.otherStyle ?: return id
        return styles.find(style) { it.numberId }?.let(lists::get)?.kind ?: id
    }

    private fun show(number: Int, format: String): String = when (format) {
        "none", "bullet" -> ""
        "decimalZero" -> number.toString().padStart(2, '0')
        "upperRoman" -> Numbers.upperRoman(number)
        "lowerRoman" -> Numbers.lowerRoman(number)
        "upperLetter" -> Numbers.letters(number).uppercase()
        "lowerLetter" -> Numbers.letters(number)
        "arabicAlpha" -> Numbers.arabicLetters(number)
        "arabicAbjad" -> Numbers.abjad(number)
        else -> number.toString()
    }

    private companion object {
        const val LEVELS = 9
        val places = Regex("%([1-9])")
    }
}
