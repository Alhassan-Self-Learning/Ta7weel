package com.ta7weel.engine.office

/** A piece of text with one look. [link] is a complete address on the internet, or null. */
internal data class Run(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val link: String? = null
)

/** What stands in front of a paragraph in a list. [label] is empty for a paragraph that only keeps the distance. */
internal data class Mark(val level: Int, val label: String)

/** What is left of a document when only its text matters. */
internal sealed interface Block {
    /**
     * About how many characters this becomes. A file can say that a row is there a million times, also inside of
     * another such row, so a few letters can stand for more text than the phone has room for.
     */
    val size: Long

    data class Paragraph(
        val runs: List<Run>,
        /** From 1, or 0 for normal text. */
        val heading: Int = 0,
        val mark: Mark? = null,
        /** Only when the document says so. Otherwise the first letter decides. */
        val isRightToLeft: Boolean = false
    ) : Block {
        val text get() = runs.joinToString("") { it.text }
        val isBlank get() = runs.all { it.text.isBlank() }
        override val size
            get() = 1L + (mark?.run { label.length + level } ?: 0) +
                runs.sumOf { it.text.length + (it.link?.length ?: 0) }
    }

    /** Every row has a place for each column. The places that a merged cell covers are null. */
    data class Table(val rows: List<List<Cell?>>) : Block {
        override val size by lazy { rows.sumOf { row -> 1L + row.sumOf { it?.size ?: 1L } }.coerceAtMost(HUGE) }
    }

    /** The next blocks are on this slide. */
    data class Slide(val number: Int) : Block {
        override val size get() = 1L
    }
}

internal data class Cell(val blocks: List<Block>, val columns: Int = 1, val rows: Int = 1) {
    /** Kept, because the same cell can be in the table a million times. */
    val size: Long by lazy { 1L + blocks.sumOf { it.size }.coerceAtMost(HUGE) }
}

/** No larger number is needed, and a million of these still fit into a Long. */
private const val HUGE = 1_000_000_000_000L

/** Joins neighbours that look the same. Word cuts a sentence into many pieces. */
internal fun List<Run>.joined(): List<Run> {
    val result = mutableListOf<Run>()
    // Collected apart, because a paragraph can come in a million pieces.
    val text = StringBuilder()
    for (run in this) {
        if (run.text.isEmpty()) continue
        val last = result.lastOrNull()
        if (last != null && last.copy(text = "") != run.copy(text = "")) {
            result[result.lastIndex] = last.copy(text = text.toString())
            text.clear()
        }
        if (text.isEmpty()) result += run
        text.append(run.text)
    }
    if (result.isNotEmpty()) result[result.lastIndex] = result.last().copy(text = text.toString())
    return result
}

private val outside = Regex("(https?://|mailto:).+", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

/** Only addresses that a browser or a mail app opens. Others could start something on the phone. */
internal fun String.asLink(): String? = trim().takeIf(outside::matches)

/** The text itself, and what stands beside it. */
internal class Inline {
    val runs = mutableListOf<Run>()

    /** Text boxes and other blocks that hang on this paragraph. They come after it. */
    val after = mutableListOf<Block>()

    fun add(text: String, look: Run) {
        if (text.isNotEmpty()) runs += look.copy(text = text)
    }
}

/** Footnotes come at the end, because plain text has no pages. Each has the number that stands in the text. */
internal fun writeNotes(notes: List<List<Block>>, add: (Block) -> Unit) {
    if (notes.isNotEmpty()) add(Block.Paragraph(emptyList()))
    notes.forEachIndexed { index, blocks ->
        val label = listOf(Run("[${index + 1}] "))
        val first = blocks.firstOrNull() as? Block.Paragraph
        // Most programs put a space between their own number and the text.
        val runs = first?.runs.orEmpty().mapIndexed { place, run ->
            if (place == 0) run.copy(text = run.text.trimStart()) else run
        }
        add(first?.copy(runs = (label + runs).joined()) ?: Block.Paragraph(label))
        blocks.drop(if (first == null) 0 else 1).forEach(add)
    }
}
