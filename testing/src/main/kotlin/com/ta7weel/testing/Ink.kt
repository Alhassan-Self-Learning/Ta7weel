package com.ta7weel.testing

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Fails when [actual] does not have the same letters in the same places as [expected].
 *
 * Every dark point of one page needs a dark point of the other no more than [within] pixels away. A letter that is
 * not joined, is missing or stands elsewhere leaves points alone. Two programs that smooth the same edge do not.
 * The page is compared in small squares, and the worst one counts, so one wrong word on a full page is enough.
 */
fun assertSameInk(expected: Bitmap, actual: Bitmap, what: String, within: Int, share: Double) {
    require(abs(expected.width - actual.width) <= 2 && abs(expected.height - actual.height) <= 2) {
        "$what is ${actual.width} x ${actual.height}, and not ${expected.width} x ${expected.height}"
    }
    val one = Ink(expected)
    val other = Ink(actual)
    val worst = minOf(one.worstShareIn(other, within), other.worstShareIn(one, within), compareBy { it.share })
    if (worst.share < share) {
        val percent = (worst.share * 1000).roundToInt() / 10.0
        throw AssertionError("$what has only $percent% of its letters in place near ${worst.x}, ${worst.y}")
    }
}

private class Square(val share: Double, val x: Int, val y: Int)

private class Ink(picture: Bitmap) {
    private val width = picture.width
    private val height = picture.height
    private val dark = IntArray(width * height).let { pixels ->
        picture.copy(Bitmap.Config.ARGB_8888, false).getPixels(pixels, 0, width, 0, 0, width, height)
        BooleanArray(pixels.size) { (pixels[it] shr 8 and 0xFF) < DARK }
    }

    fun worstShareIn(other: Ink, within: Int): Square {
        var worst = Square(1.0, 0, 0)
        for (top in 0 until height step SIDE) {
            for (left in 0 until width step SIDE) {
                val share = shareIn(other, within, left, top)
                if (share < worst.share) worst = Square(share, left, top)
            }
        }
        return worst
    }

    private fun shareIn(other: Ink, within: Int, left: Int, top: Int): Double {
        var all = 0
        var found = 0
        for (y in top until minOf(top + SIDE, height)) {
            for (x in left until minOf(left + SIDE, width)) {
                if (!dark[y * width + x]) continue
                all++
                if (other.hasNear(x, y, within)) found++
            }
        }
        // The edge of a letter that reaches into a square says nothing.
        return if (all < LEAST_INK) 1.0 else found.toDouble() / all
    }

    private fun hasNear(x: Int, y: Int, within: Int): Boolean {
        for (row in maxOf(0, y - within)..minOf(height - 1, y + within)) {
            for (column in maxOf(0, x - within)..minOf(width - 1, x + within)) {
                if (dark[row * width + column]) return true
            }
        }
        return false
    }

    private companion object {
        const val DARK = 128
        const val SIDE = 40
        const val LEAST_INK = 40
    }
}
