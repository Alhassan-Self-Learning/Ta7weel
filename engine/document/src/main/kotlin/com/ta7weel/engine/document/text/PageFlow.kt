package com.ta7weel.engine.document.text

import android.graphics.Canvas

/** Where pages are drawn. One page is open at a time. */
internal interface Sheets {
    /** The width and height of the paper, in points. */
    val width: Int
    val height: Int

    fun start(): Canvas

    fun finish()
}

/** Goes down one page after the other. */
internal class PageFlow(private val sheets: Sheets, val margin: Float) {
    val width = sheets.width - 2 * margin
    private val bottom = sheets.height - margin
    private var page: Canvas? = null

    /** Where the next thing goes. */
    var y = margin
        private set

    /** Nothing is on this page yet. */
    val isFresh get() = y == margin
    val room get() = bottom - y

    /** The room of an empty page. */
    val pageRoom get() = bottom - margin

    /** The open page. The first call after a break starts a new one. */
    val canvas: Canvas get() = page ?: sheets.start().also { page = it }

    fun advance(points: Float) {
        y += points
    }

    /** Leaves a gap, but never at the top of a page. */
    fun gap(points: Float) {
        if (!isFresh) y = minOf(y + points, bottom)
    }

    fun breakPage() {
        // An empty page counts too, when something was left out on purpose.
        canvas
        sheets.finish()
        page = null
        y = margin
    }

    /** Call once at the end. A text without anything in it is still one page. */
    fun end() = breakPage()
}
