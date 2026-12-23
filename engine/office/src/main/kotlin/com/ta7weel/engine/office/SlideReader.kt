package com.ta7weel.engine.office

/** Reads the text of the slides in a PPTX file, without hidden slides and without the notes of the speaker. */
internal class SlideReader(
    private val archive: OfficeArchive,
    private val checkStop: () -> Unit,
    private val add: (Block) -> Unit
) {
    private val drawings = DrawingText(archive)

    fun read(onShare: (Float) -> Unit) {
        val main = archive.mainPart("ppt/presentation.xml")
        val relations = archive.relations(main)
        val slides = mutableListOf<String>()
        archive.require(main) { xml ->
            xml.read { list ->
                if (list == "sldIdLst") {
                    xml.read { relations[xml.relationId()]?.takeUnless { it.isOutside }?.let { slides += it.target } }
                }
            }
        }
        slides.forEachIndexed { index, part ->
            checkStop()
            archive.read(part) { xml ->
                if (xml.attribute("show") in setOf("0", "false")) return@read
                val slide = Slide(archive.relations(part))
                slide.shapes(xml)
                add(Block.Slide(index + 1))
                // The title can be drawn after everything else.
                slide.title.forEach(add)
                slide.others.forEach(add)
            }
            onShare((index + 1f) / slides.size)
        }
    }

    private inner class Slide(private val relations: Map<String, Relation>) {
        val title = mutableListOf<Block>()
        val others = mutableListOf<Block>()

        fun shapes(xml: XmlPart): Unit = xml.read { name ->
            when (name) {
                "sp" -> shape(xml)

                "graphicFrame" -> frame(xml)

                "AlternateContent" -> {
                    var isTaken = false
                    xml.read {
                        if (!isTaken) {
                            isTaken = true
                            shapes(xml)
                        }
                    }
                }

                "timing", "transition", "extLst", "bg" -> Unit

                else -> shapes(xml)
            }
        }

        private fun frame(xml: XmlPart) {
            var isHidden = false
            xml.read { name ->
                when (name) {
                    "nvGraphicFramePr" -> xml.read { if (it == "cNvPr") isHidden = xml.isHidden() }
                    "graphic" -> if (!isHidden) graphic(xml)
                }
            }
        }

        private fun graphic(xml: XmlPart): Unit = xml.read { name ->
            when (name) {
                "tbl" -> table(xml)
                "relIds" -> others += drawings.diagram(xml, relations)
                else -> graphic(xml)
            }
        }

        private fun shape(xml: XmlPart) {
            var kind: String? = null
            var isHidden = false
            xml.read { name ->
                when (name) {
                    "nvSpPr" -> xml.read { part ->
                        when (part) {
                            "cNvPr" -> isHidden = xml.isHidden()
                            "nvPr" -> xml.read { if (it == "ph") kind = xml.attribute("type") }
                        }
                    }

                    "txBody" -> when {
                        isHidden || kind in repeated -> Unit
                        kind == "title" || kind == "ctrTitle" -> text(xml, heading = 2, title)
                        else -> text(xml, heading = 0, others)
                    }
                }
            }
        }

        private fun text(xml: XmlPart, heading: Int, blocks: MutableList<Block>) {
            val lists = DrawingText.Lists()
            // An empty line between two boxes keeps them apart in plain text.
            blocks += Block.Paragraph(emptyList())
            xml.read { if (it == "p") blocks += drawings.paragraph(xml, relations, lists, heading) }
        }

        private fun table(xml: XmlPart) {
            val rows = mutableListOf<List<Cell?>>()
            xml.read { name ->
                if (name != "tr") return@read
                val row = mutableListOf<Cell?>()
                xml.read { if (it == "tc") row += cell(xml) }
                rows += row
            }
            if (rows.isNotEmpty()) others += Block.Table(rows)
        }

        private fun cell(xml: XmlPart): Cell? {
            val isCovered = listOf("hMerge", "vMerge").any { xml.attribute(it) in setOf("1", "true") }
            val columns = xml.attribute("gridSpan")?.toIntOrNull()?.coerceIn(1, MOST_SPAN) ?: 1
            val rows = xml.attribute("rowSpan")?.toIntOrNull()?.coerceIn(1, MOST_SPAN) ?: 1
            val blocks = mutableListOf<Block>()
            xml.read { name ->
                if (name == "txBody") {
                    val lists = DrawingText.Lists()
                    xml.read { if (it == "p") blocks += drawings.paragraph(xml, relations, lists) }
                }
            }
            return if (isCovered) null else Cell(blocks, columns, rows)
        }

        private fun XmlPart.isHidden() = attribute("hidden") in setOf("1", "true")
    }

    private companion object {
        const val MOST_SPAN = 1000

        /** The same on every slide: number, date, and the lines above and below. */
        val repeated = setOf("sldNum", "dt", "ftr", "hdr")
    }
}
