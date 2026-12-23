package com.ta7weel.engine.office

import org.junit.Assert.assertEquals
import org.junit.Test

class CellValuesTest {
    @Test
    fun theLookOfANumberTellsWhatItIs() {
        val expected = mapOf(
            "General" to CellKind.Number,
            "0" to CellKind.Number,
            "#,##0.00" to CellKind.Number,
            "0.00E+00" to CellKind.Number,
            "# ?/?" to CellKind.Number,
            "#,##0.000 \"ر.ع.\"" to CellKind.Number,
            "[Red]#,##0 \"days\"" to CellKind.Number,
            "_-* #,##0.00\\ \"€\"_-" to CellKind.Number,
            "[\$SAR] #,##0" to CellKind.Number,
            "0;\"no date\"" to CellKind.Number,
            "@" to CellKind.Number,
            "0.0%" to CellKind.Percent,
            "00000" to CellKind.Padded(5),
            "yyyy-mm-dd" to CellKind.Date,
            "[$-1010000]yyyy/mm/dd;@" to CellKind.Date,
            "mmm" to CellKind.Date,
            "d/m" to CellKind.Date,
            "h:mm AM/PM" to CellKind.Time,
            "mm:ss.0" to CellKind.Time,
            "dd/mm/yyyy h:mm" to CellKind.DateTime,
            "[h]:mm:ss" to CellKind.Duration,
            "[mm]:ss" to CellKind.Duration
        )
        expected.forEach { (format, kind) -> assertEquals(format, kind, CellKind.of(format)) }
    }

    @Test
    fun datesCountFromTheDayThatExcelCountsFrom() {
        fun date(value: String, is1904: Boolean = false) = CellValues.show(value, CellKind.Date, is1904)
        assertEquals("1900-01-01", date("1"))
        assertEquals("1900-02-28", date("59"))
        assertEquals("A day that never was, and that Excel shows", "1900-02-29", date("60"))
        assertEquals("1900-03-01", date("61"))
        assertEquals("2000-02-29", date("36585"))
        assertEquals("2026-07-15", date("46218.9"))
        assertEquals("9999-12-31", date("2958465"))
        assertEquals("2026-07-15", date("44756", is1904 = true))
        assertEquals("Excel shows only signs for these", "-5", date("-5"))
        assertEquals("2958466", date("2958466"))
        assertEquals("not a number", date("not a number"))
    }

    @Test
    fun timesAreRoundedToASecond() {
        assertEquals("14:30:00", CellValues.show("0.60416666666666663", CellKind.Time))
        assertEquals("2026-07-15 14:30:00", CellValues.show("46218.604166666664", CellKind.DateTime))
        assertEquals("2026-07-16 00:00:00", CellValues.show("46218.999999999", CellKind.DateTime))
        assertEquals("30:15:00", CellValues.show("1.2604166666666667", CellKind.Duration))
        assertEquals("-01:00:00", CellValues.show("-0.041666666666666664", CellKind.Duration))
    }

    @Test
    fun numbersAreWholeAndPlain() {
        fun number(value: String) = CellValues.show(value, CellKind.Number)
        assertEquals("0.3", number("0.30000000000000004"))
        assertEquals("1000000", number("1E6"))
        assertEquals("0.00015", number("1.5E-4"))
        assertEquals("968900000001", number("968900000001"))
        assertEquals("0", number("0.0"))
        assertEquals("-12.5", number("-12.50"))
        assertEquals("1E+300", number("1E300"))
        assertEquals("5%", CellValues.show("0.05", CellKind.Percent))
        assertEquals("7.25%", CellValues.show("7.2499999999999995E-2", CellKind.Percent))
        assertEquals("00042", CellValues.show("42", CellKind.Padded(5)))
        // A number that would need gigabytes of zeros stays as it is.
        assertEquals("1E999999999", CellValues.show("1E999999999", CellKind.Percent))
    }

    @Test
    fun openDocumentWritesDatesAsText() {
        assertEquals("2026-07-15", CellValues.isoDate("2026-07-15"))
        assertEquals("2026-07-15 14:30:00", CellValues.isoDate("2026-07-15T14:30:00.000000000"))
        assertEquals("nonsense", CellValues.isoDate("nonsense"))
        assertEquals("14:30:05", CellValues.isoTime("PT14H30M05S"))
        assertEquals("30:15:00", CellValues.isoTime("P1DT6H15M"))
        assertEquals("nonsense", CellValues.isoTime("nonsense"))
    }

    @Test
    fun numbersOfLists() {
        assertEquals(listOf("a", "z", "aa", "bb"), listOf(1, 26, 27, 28).map { Numbers.letters(it) })
        assertEquals(listOf("i", "iv", "xiv", "mcmxcix"), listOf(1, 4, 14, 1999).map(Numbers::lowerRoman))
        assertEquals(listOf("أ", "ب", "ت", "ي", "أأ"), listOf(1, 2, 3, 28, 29).map(Numbers::arabicLetters))
        assertEquals(listOf("أ", "ب", "ج", "د"), (1..4).map(Numbers::abjad))
        assertEquals("0", Numbers.letters(0))
    }
}
