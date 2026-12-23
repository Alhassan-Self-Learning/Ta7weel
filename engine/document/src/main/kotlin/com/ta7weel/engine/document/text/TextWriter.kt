package com.ta7weel.engine.document.text

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristic
import android.text.TextDirectionHeuristics
import android.text.TextPaint

/**
 * Draws blocks of text with Android's own text layout, which joins Arabic letters and puts mixed directions in order.
 *
 * Each paragraph starts on the side of its first letter. One without letters, such as a date, follows the one before.
 */
internal class TextWriter(
    private val flow: PageFlow,
    private val fonts: DocumentFonts,
    startsRtl: Boolean,
    private val checkStop: () -> Unit = {}
) {
    private var rtl = startsRtl
    private val line = Paint().apply {
        color = LINE
        strokeWidth = 0.75f
    }
    private val fill = Paint().apply { color = SHADE }

    fun write(block: Block) {
        when (block) {
            is Block.Text -> write(block)
            is Block.Code -> write(block)
            is Block.Table -> TableWriter(flow, fonts, rtl) { _, _ -> checkStop() }.write(block.rows)
            Block.Rule -> rule()
        }
    }

    private fun rule() {
        flow.gap(RULE_GAP)
        if (flow.room < 1) flow.breakPage()
        flow.canvas.drawLine(flow.margin, flow.y, flow.margin + flow.width, flow.y, line)
        flow.advance(1f)
        flow.gap(RULE_GAP)
    }

    private fun write(block: Block.Text) {
        flow.gap(block.before)
        val paint = fonts.paint(block.size, block.bold)
        if (block.keepWithNext && flow.room < block.size * KEEP_LINES) flow.breakPage()
        if (block.text.isBlank()) {
            // Empty lines at the top of a page would only push the text down.
            flow.gap(paint.fontSpacing)
            return
        }
        val direction = if (rtl) TextDirectionHeuristics.FIRSTSTRONG_RTL else TextDirectionHeuristics.FIRSTSTRONG_LTR
        var first = true
        lines(block.text, paint, flow.width - block.indent, direction) { part, height ->
            rtl = part.isRtl
            val left = flow.margin + if (rtl) 0f else block.indent.toFloat()
            flow.canvas.draw(part, left, flow.y)
            if (first && block.marker != null) marker(block, paint, part.getLineBaseline(0))
            repeat(block.quotes) { level -> quoteLine(level, height) }
            first = false
        }
        flow.gap(block.after)
    }

    private fun marker(block: Block.Text, paint: TextPaint, baseline: Int) {
        // The marks around it put the dot of a number on the far side, as Arabic readers expect.
        val marker = checkNotNull(block.marker).let { if (rtl) "\u200F$it\u200F" else it }
        val width = paint.measureText(marker)
        val space = block.indent - MARKER_GAP
        val x = if (rtl) flow.margin + flow.width - space else flow.margin + space - width
        flow.canvas.drawText(marker, x, flow.y + baseline, paint)
    }

    private fun quoteLine(level: Int, height: Float) {
        val inside = level * QUOTE_INDENT + 3f
        val x = if (rtl) flow.margin + flow.width - inside else flow.margin + inside
        flow.canvas.drawLine(x, flow.y, x, flow.y + height, line)
    }

    private fun write(block: Block.Code) {
        val paint = fonts.paint(CODE, face = fonts.mono)
        val left = flow.margin + block.indent
        val width = flow.width - block.indent
        flow.gap(CODE_GAP)
        shade(left, width)
        block.text.trimEnd('\n').split('\n').forEach { text ->
            // A space keeps the height of an empty line.
            lines(text.ifEmpty { " " }, paint, width - 2 * CODE_GAP, TextDirectionHeuristics.LTR) { part, height ->
                flow.canvas.drawRect(left, flow.y, left + width, flow.y + height, fill)
                flow.canvas.draw(part, left + CODE_GAP, flow.y)
            }
        }
        shade(left, width)
        flow.gap(CODE_GAP)
    }

    /** The edge above and below the code. At the end of a page there is no need for one. */
    private fun shade(left: Float, width: Float) {
        if (flow.room < CODE_EDGE) return
        flow.canvas.drawRect(left, flow.y, left + width, flow.y + CODE_EDGE, fill)
        flow.advance(CODE_EDGE)
    }

    /** Gives [draw] as many lines at a time as fit on the page. The flow stands where they belong. */
    private fun lines(
        text: CharSequence,
        paint: TextPaint,
        width: Float,
        direction: TextDirectionHeuristic,
        draw: (StaticLayout, Float) -> Unit
    ) {
        for (piece in pieces(text)) {
            var from = piece.first
            val end = piece.last + 1
            var side = direction
            while (from < end) {
                checkStop()
                val rest = layout(text, from, end, paint, width, side)
                val fitting = rest.linesWithin(flow.room)
                if (fitting < minOf(rest.lineCount, LEAST_LINES) && !flow.isFresh) {
                    flow.breakPage()
                    continue
                }
                val count = fitting.coerceAtLeast(1)
                val to = rest.getLineEnd(count - 1)
                val part = if (count == rest.lineCount) {
                    rest
                } else {
                    layout(text, from, text.endWithoutBreak(from, to), paint, width, side)
                }
                draw(part, part.height.toFloat())
                flow.advance(part.height.toFloat())
                // The rest of a paragraph keeps the side of its start.
                side = if (rest.isRtl) TextDirectionHeuristics.RTL else TextDirectionHeuristics.LTR
                from = to
            }
        }
    }

    companion object {
        const val QUOTE_INDENT = 14
        private const val CODE = 9f
        private const val CODE_GAP = 6f
        private const val CODE_EDGE = 4f
        private const val RULE_GAP = 8f
        private const val MARKER_GAP = 6f

        /** A heading needs room for itself and two lines below it. */
        private const val KEEP_LINES = 4.5f

        /** One line of a paragraph alone at the end of a page is hard to follow. */
        private const val LEAST_LINES = 2
        private val LINE = Color.rgb(0xB8, 0xBE, 0xC4)
        private val SHADE = Color.rgb(0xF1, 0xF3, 0xF5)

        /** Android's layout cannot be interrupted, and a file can be a single line of many megabytes. */
        private const val LONGEST_PIECE = 8_000

        private fun pieces(text: CharSequence): Sequence<IntRange> = sequence {
            var from = 0
            while (from < text.length) {
                var to = minOf(from + LONGEST_PIECE, text.length)
                if (to < text.length) {
                    val space = (to downTo from + LONGEST_PIECE / 2).firstOrNull { text[it] == ' ' }
                    to = space?.plus(1) ?: if (Character.isLowSurrogate(text[to])) to - 1 else to
                }
                yield(from until to)
                from = to
            }
        }
    }
}

internal fun Canvas.draw(text: Layout, x: Float, y: Float) {
    save()
    translate(x, y)
    text.draw(this)
    restore()
}

internal val Layout.isRtl get() = getParagraphDirection(0) == Layout.DIR_RIGHT_TO_LEFT

internal fun Layout.linesWithin(height: Float): Int = (0 until lineCount).count { getLineBottom(it) <= height }

/** A line break at the very end would add an empty line. */
internal fun CharSequence.endWithoutBreak(from: Int, to: Int) = if (to - 1 > from &&
    this[to - 1] == '\n'
) {
    to - 1
} else {
    to
}

internal fun DocumentFonts.paint(
    size: Float,
    bold: Boolean = false,
    face: Typeface = if (bold) this.bold else regular
) = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
    typeface = face
    textSize = size
    color = Color.BLACK
}

internal fun layout(
    text: CharSequence,
    from: Int,
    to: Int,
    paint: TextPaint,
    width: Float,
    direction: TextDirectionHeuristic,
    alignment: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL
): StaticLayout = StaticLayout.Builder.obtain(text, from, to, paint, width.toInt().coerceAtLeast(1))
    .setTextDirection(direction)
    .setAlignment(alignment)
    .setIncludePad(false)
    .setUseLineSpacingFromFallbacks(true)
    .setLineSpacing(0f, LINE_SPACING)
    .build()

private const val LINE_SPACING = 1.1f

/** The direction of the first letter that has one. False when there is none. */
internal fun startsRtl(text: CharSequence): Boolean {
    var index = 0
    while (index < text.length) {
        val point = Character.codePointAt(text, index)
        when (Character.getDirectionality(point)) {
            Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return true
            Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return false
        }
        index += Character.charCount(point)
    }
    return false
}
