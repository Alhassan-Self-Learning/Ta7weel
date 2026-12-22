package com.ta7weel.core.model

import java.text.Normalizer
import java.util.Locale

/**
 * Turns names and search words into the form they are compared in.
 *
 * Arabic is often typed without hamza, dots or vowel marks, so the variants of a letter become one letter.
 * Upper case, accents and the three sets of digits stop mattering too.
 */
object SearchText {
    private val marks = Regex("\\p{Mn}+")
    private val spaces = Regex("\\s+")
    private const val TATWEEL = 'ـ'

    fun normalize(text: String): String = Normalizer
        // Splits أ into ا and a hamza mark, and é into e and an accent. Also undoes joined Arabic letter forms.
        .normalize(text, Normalizer.Form.NFKD)
        .replace(marks, "")
        .filter { it != TATWEEL }
        .map(::plain)
        .joinToString("")
        .lowercase(Locale.ROOT)
        .replace(spaces, " ")
        .trim()

    private fun plain(letter: Char): Char = when (letter) {
        'ٱ' -> 'ا'
        'ى', 'ی' -> 'ي'
        'ة', 'ہ', 'ە' -> 'ه'
        'ک' -> 'ك'
        in '٠'..'٩' -> '0' + (letter - '٠')
        in '۰'..'۹' -> '0' + (letter - '۰')
        else -> letter
    }
}
