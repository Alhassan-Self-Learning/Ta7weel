package com.ta7weel.engine.office

/** What the look of a run or a paragraph says that still matters in plain text. */
internal class WordStyle(
    val basedOn: String? = null,
    val outline: Int? = null,
    val numberId: String? = null,
    val level: Int? = null,
    val isRightToLeft: Boolean? = null,
    val bold: Boolean? = null,
    val italic: Boolean? = null,
    val hidden: Boolean? = null
)

/** The styles of a DOCX file. Most of what they say is about looks, and is not read. */
internal class WordStyles(archive: OfficeArchive, part: String?) {
    private val styles = mutableMapOf<String, WordStyle>()

    init {
        if (part != null) {
            archive.read(part) { xml -> xml.read { if (it == "style") read(xml) } }
        }
    }

    private fun read(xml: XmlPart) {
        val id = xml.attribute("styleId") ?: return
        var name = ""
        var basedOn: String? = null
        var paragraph = ParagraphLook()
        var look = RunLook()
        xml.read { child ->
            when (child) {
                "name" -> name = xml.attribute("val").orEmpty()
                "basedOn" -> basedOn = xml.attribute("val")
                "pPr" -> paragraph = ParagraphLook.read(xml)
                "rPr" -> look = RunLook.read(xml)
            }
        }
        // The title of a document has no level of its own.
        val outline = paragraph.outline ?: if (name.equals("title", ignoreCase = true)) 0 else null
        styles[id] = WordStyle(
            basedOn,
            outline,
            paragraph.numberId,
            paragraph.level,
            paragraph.isRightToLeft,
            look.bold,
            look.italic,
            look.hidden
        )
    }

    /** The first answer on the way from a style to the ones it is based on. */
    fun <T : Any> find(id: String?, value: (WordStyle) -> T?): T? = generateSequence(id?.let(styles::get)) {
        it.basedOn?.let(styles::get)
    }.take(MOST_STEPS).firstNotNullOfOrNull(value)

    private companion object {
        /** A damaged file can lead in a circle. */
        const val MOST_STEPS = 20
    }
}

internal class ParagraphLook(
    val style: String? = null,
    val outline: Int? = null,
    val numberId: String? = null,
    val level: Int? = null,
    val isRightToLeft: Boolean? = null,
    /** Someone deleted the end of this paragraph, and nobody has accepted that yet. */
    val isDeleted: Boolean = false
) {
    companion object {
        fun read(xml: XmlPart): ParagraphLook {
            var style: String? = null
            var outline: Int? = null
            var numberId: String? = null
            var level: Int? = null
            var isRightToLeft: Boolean? = null
            var isDeleted = false
            xml.read { child ->
                when (child) {
                    "pStyle" -> style = xml.attribute("val")

                    // Nine is the level of normal text.
                    "outlineLvl" -> outline = xml.attribute("val")?.toIntOrNull()?.takeIf { it in 0..8 } ?: -1

                    "bidi" -> isRightToLeft = xml.isOn()

                    "numPr" -> xml.read {
                        when (it) {
                            "ilvl" -> level = xml.attribute("val")?.toIntOrNull()
                            "numId" -> numberId = xml.attribute("val")
                        }
                    }

                    "rPr" -> xml.read { if (it == "del" || it == "moveFrom") isDeleted = true }
                }
            }
            return ParagraphLook(style, outline, numberId, level, isRightToLeft, isDeleted)
        }
    }
}

internal class RunLook(
    val style: String? = null,
    val bold: Boolean? = null,
    val italic: Boolean? = null,
    val hidden: Boolean? = null
) {
    companion object {
        fun read(xml: XmlPart): RunLook {
            var style: String? = null
            // Arabic and Hebrew letters have switches of their own.
            var isComplex = false
            val latin = arrayOfNulls<Boolean>(2)
            val complex = arrayOfNulls<Boolean>(2)
            var hidden: Boolean? = null
            xml.read { child ->
                when (child) {
                    "rStyle" -> style = xml.attribute("val")
                    "rtl", "cs" -> isComplex = isComplex || xml.isOn()
                    "b" -> latin[0] = xml.isOn()
                    "i" -> latin[1] = xml.isOn()
                    "bCs" -> complex[0] = xml.isOn()
                    "iCs" -> complex[1] = xml.isOn()
                    "vanish" -> hidden = xml.isOn()
                }
            }
            val (bold, italic) = if (isComplex) complex else latin
            return RunLook(style, bold, italic, hidden)
        }
    }
}

/** A switch without a value is on. */
internal fun XmlPart.isOn() = attribute("val") !in setOf("0", "false", "off")
