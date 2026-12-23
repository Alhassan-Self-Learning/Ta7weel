package com.ta7weel.engine.office

/** Writes the numbers of lists the way the document asks for. */
internal object Numbers {
    private val roman = listOf(
        1000 to "m", 900 to "cm", 500 to "d", 400 to "cd", 100 to "c", 90 to "xc",
        50 to "l", 40 to "xl", 10 to "x", 9 to "ix", 5 to "v", 4 to "iv", 1 to "i"
    )
    private const val ARABIC_ALPHABET = "أبتثجحخدذرزسشصضطظعغفقكلمنهوي"
    private const val ARABIC_ABJAD = "أبجدهوزحطيكلمنسعفصقرشتثخذضظغ"

    /** Always in English. Word uses the language of the paragraph. */
    fun ordinal(number: Int): String = number.toString() + when {
        number % 100 in 11..13 -> "th"
        number % 10 == 1 -> "st"
        number % 10 == 2 -> "nd"
        number % 10 == 3 -> "rd"
        else -> "th"
    }

    fun lowerRoman(number: Int): String {
        if (number !in 1..4999) return number.toString()
        var rest = number
        return buildString {
            for ((value, sign) in roman) {
                while (rest >= value) {
                    append(sign)
                    rest -= value
                }
            }
        }
    }

    fun upperRoman(number: Int) = lowerRoman(number).uppercase()

    /** a to z, and then aa, bb, cc, as Word and LibreOffice count. */
    fun letters(number: Int, alphabet: String = "abcdefghijklmnopqrstuvwxyz"): String {
        if (number !in 1..alphabet.length * 20) return number.toString()
        return alphabet[(number - 1) % alphabet.length].toString().repeat((number - 1) / alphabet.length + 1)
    }

    fun arabicLetters(number: Int) = letters(number, ARABIC_ALPHABET)

    fun abjad(number: Int) = letters(number, ARABIC_ABJAD)
}
