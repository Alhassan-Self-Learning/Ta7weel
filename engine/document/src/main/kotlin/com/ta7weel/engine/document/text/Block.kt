package com.ta7weel.engine.document.text

import android.graphics.Typeface
import android.text.TextPaint
import android.text.style.MetricAffectingSpan

/** One piece of a text document, from top to bottom. */
internal sealed interface Block {
    /** A paragraph, a heading or an item of a list. */
    data class Text(
        val text: CharSequence,
        val size: Float = BODY,
        val bold: Boolean = false,
        /** Moves the text away from the side where it starts, in points. */
        val indent: Int = 0,
        /** Stands in front of the text, in the space of [indent]. */
        val marker: String? = null,
        /** Lines beside the text, one for each level of a quotation. */
        val quotes: Int = 0,
        val before: Float = 0f,
        val after: Float = 0f,
        /** Stays on the same page as the start of the next block. */
        val keepWithNext: Boolean = false
    ) : Block

    /** Program code: letters of one width on grey, always from left to right. */
    data class Code(val text: String, val indent: Int = 0) : Block

    /** The first row names the columns. */
    data class Table(val rows: List<List<CharSequence>>) : Block

    data object Rule : Block

    companion object {
        const val BODY = 11f
    }
}

/** Letters from another font, such as a bold one. Android would only draw the usual ones thicker. */
internal class FaceSpan(private val face: Typeface) : MetricAffectingSpan() {
    override fun updateMeasureState(paint: TextPaint) {
        paint.typeface = face
    }

    override fun updateDrawState(paint: TextPaint) {
        paint.typeface = face
    }
}
