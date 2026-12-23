package com.ta7weel.engine.document.text

import java.text.Bidi
import java.text.Normalizer

/**
 * Turns letters as they stand on a page, from left to right, into the order in which they are read.
 *
 * A PDF stores where each letter is, and not what comes first. PdfBox orders each word on its own, which mixes up the
 * parts of a line that has Arabic and English.
 */
internal object ReadingOrder {
    private const val MIRRORED = "()[]{}<>«»"

    /** What one place on the page stands for, prepared for [ofLine]. An Arabic sign can stand for several letters. */
    fun ofSign(sign: String): String {
        val plain = if (sign.any { it in '\uFB00'..'\uFDFF' || it in '\uFE70'..'\uFEFC' }) {
            Normalizer.normalize(sign, Normalizer.Form.NFKC)
        } else {
            sign
        }
        // Its letters are in reading order already, and the line will be turned around.
        return if (plain.length > 1 && plain.any(::isRightToLeft)) plain.reversed() else plain
    }

    /** The direction with more letters is the one of the line. */
    fun ofLine(line: String): String {
        val rightToLeft = line.count(::isRightToLeft)
        if (rightToLeft == 0) return line
        val leftToRight = line.count { it.isLetter() } - rightToLeft
        if (rightToLeft >= leftToRight) return turned(line)
        val levels = Bidi(line, Bidi.DIRECTION_LEFT_TO_RIGHT)
        return buildString {
            var start = 0
            while (start < line.length) {
                val isTurned = levels.getLevelAt(start) > 0
                var end = start + 1
                while (end < line.length && levels.getLevelAt(end) > 0 == isTurned) end++
                val part = line.substring(start, end)
                append(if (isTurned) turned(part) else part)
                start = end
            }
        }
    }

    /** Reads from the right. Numbers and foreign words in between are turned back. */
    private fun turned(part: String): String {
        val text = part.reversed()
        val levels = Bidi(withNumbersInNames(text), Bidi.DIRECTION_RIGHT_TO_LEFT)
        return (0 until levels.runCount).joinToString("") { run ->
            val piece = text.substring(levels.getRunStart(run), levels.getRunLimit(run))
            if (levels.getRunLevel(run) % 2 == 0) piece.reversed() else piece.map(::mirrored).joinToString("")
        }
    }

    /**
     * "Android 10" and "10 Android" look the same between Arabic words, and the first is far more usual. A number is
     * therefore a part of the foreign words beside it.
     */
    private fun withNumbersInNames(text: String): String {
        val result = StringBuilder(text)
        var start = 0
        while (start < text.length) {
            var end = start
            while (end < text.length && !isRightToLeft(text[end])) end++
            if ((start until end).any { text[it].isLetter() }) {
                for (index in start until end) if (text[index] in '0'..'9') result[index] = 'a'
            }
            start = end + 1
        }
        return result.toString()
    }

    // A bracket opens to the other side on a line that is read from the right.
    private fun mirrored(letter: Char): Char = MIRRORED.indexOf(letter).let {
        if (it <
            0
        ) {
            letter
        } else {
            MIRRORED[it xor 1]
        }
    }

    private fun isRightToLeft(letter: Char) = when (Character.getDirectionality(letter)) {
        Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> true
        else -> false
    }
}
