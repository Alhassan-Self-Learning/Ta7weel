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
        // Some programs, Android's among them, do not say what a sign above a letter is.
        val known = sign.replace("\u0000", "")
        val plain = if (known.any { it in '\uFB00'..'\uFDFF' || it in '\uFE70'..'\uFEFC' }) {
            Normalizer.normalize(known, Normalizer.Form.NFKC)
        } else {
            known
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
        return pieces(Bidi(line, Bidi.DIRECTION_LEFT_TO_RIGHT)) { it > 0 }.joinToString("") { (range, isTurned) ->
            line.substring(range).let { if (isTurned) turned(it) else it }
        }
    }

    /** Reads from the right. Numbers and foreign words in between are turned back. */
    private fun turned(part: String): String {
        val text = part.reversed()
        val levels = Bidi(withNumbersInNames(text), Bidi.DIRECTION_RIGHT_TO_LEFT)
        return pieces(levels) { it % 2 == 0 }.joinToString("") { (range, isForeign) ->
            val piece = text.substring(range)
            if (isForeign) piece.reversed() else piece.map(::mirrored).joinToString("")
        }
    }

    /**
     * Parts next to each other for which [test] of their level says the same, in the order of the text.
     *
     * The runs of [Bidi] would do, but Android counts them in the order in which they are seen, and Java does not.
     */
    private fun pieces(levels: Bidi, test: (Int) -> Boolean): List<Pair<IntRange, Boolean>> {
        val pieces = mutableListOf<Pair<IntRange, Boolean>>()
        for (index in 0 until levels.length) {
            val result = test(levels.getLevelAt(index))
            val last = pieces.lastOrNull()
            if (last?.second == result) {
                pieces[pieces.lastIndex] = last.first.first..index to result
            } else {
                pieces += index..index to result
            }
        }
        return pieces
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
    private fun mirrored(letter: Char): Char {
        val index = MIRRORED.indexOf(letter)
        return if (index < 0) letter else MIRRORED[index xor 1]
    }

    private fun isRightToLeft(letter: Char) = when (Character.getDirectionality(letter)) {
        Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> true
        else -> false
    }
}
