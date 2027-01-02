package com.ta7weel.core.designsystem

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.designsystem.component.announcedPercent
import com.ta7weel.core.designsystem.component.isolateLatinEnding
import com.ta7weel.core.designsystem.format.ValueFormatter
import com.ta7weel.core.designsystem.theme.pairedTypeface
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TextTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val english = ValueFormatter(Locale.ENGLISH)
    private val arabic = ValueFormatter(Locale.forLanguageTag("ar-OM"))

    @Test
    fun theLinesOfAVideoHaveNoSignForThousands() {
        assertEquals("1080", english.lines(1080))
        assertEquals("1080", arabic.lines(1080))
    }

    @Test
    fun arabicLettersInAnEnglishScreenUsePlex() {
        val paired = pairedTypeface(context, R.font.plex_sans_medium, R.font.plex_sans_arabic_medium, 500)
        val word = "تحويل"
        assertEquals(
            width(word, context.resources.getFont(R.font.plex_sans_arabic_medium)),
            width(word, paired),
            0.01f
        )
        assertNotEquals(width(word, Typeface.SANS_SERIF), width(word, paired), 0.01f)
    }

    @Test
    fun allDigitsHaveOneWidth() {
        val font = pairedTypeface(context, R.font.plex_sans_regular, R.font.plex_sans_arabic_regular, 400)
        assertEquals(1, ('0'..'9').map { width(it.toString(), font) }.toSet().size)
    }

    @Test
    fun sizes() {
        assertEquals("812 byte", english.fileSize(812).replace("bytes", "byte"))
        assertEquals("412 kB", english.fileSize(412_000))
        assertEquals("14.2 MB", english.fileSize(14_200_000))
        assertEquals("1.3 GB", english.fileSize(1_260_000_000))
        assertEquals("420 MB", english.fileSize(420_400_000))
    }

    @Test
    fun decimals() {
        assertEquals(listOf("2", "0.5", "1.3"), listOf(2.0, 0.5, 1.26).map(english::decimal))
    }

    @Test
    fun arabicUsesDigitsOfOneWidth() {
        listOf(
            arabic.decimal(2.5),
            arabic.fileSize(14_200_000),
            arabic.percent(62),
            arabic.count(1250),
            arabic.duration(3729)
        ).forEach {
            assertEquals("$it has other digits", false, it.any { char -> char in '٠'..'٩' })
        }
        assertEquals("1:02:09", arabic.duration(3729))
        assertEquals("3:05", english.duration(185))
        assertEquals(
            listOf("0:00.0", "0:12.3", "1:02:09.9"),
            listOf(49L, 12_399L, 3_729_999L).map(english::exactDuration)
        )
    }

    @Test
    fun datesAreWrittenOutInTheLanguageOfTheScreen() {
        val day = ZonedDateTime.of(2026, 12, 23, 12, 0, 0, 0, ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals("December 2026" to "December 23, 2026", english.month(day) to english.day(day))
        assertEquals("ديسمبر 2026" to "23 ديسمبر 2026", arabic.month(day) to arabic.day(day))
    }

    @Test
    fun aDayIsTheSameInEveryTimeZone() {
        val day = LocalDate.of(2026, 12, 23)
        assertEquals("Dec 23, 2026", english.date(day))
        assertTrue(arabic.date(day), "23" in arabic.date(day) && "2026" in arabic.date(day))
    }

    @Test
    fun arabicFileNamesKeepTheirEndingTogether() {
        assertEquals("المحاضرة \u20664.mkv\u2069", isolateLatinEnding("المحاضرة 4.mkv"))
        assertEquals("العقد.\u2066pdf\u2069", isolateLatinEnding("العقد.pdf"))
        assertEquals("report (1).pdf", isolateLatinEnding("report (1).pdf"))
        assertEquals("ملف", isolateLatinEnding("ملف"))
    }

    @Test
    fun talkBackHearsEachQuarterOnly() {
        val heard = (0..100).map(::announcedPercent).distinct()
        assertEquals(listOf(0, 25, 50, 75, 100), heard)
    }

    private fun width(text: String, typeface: Typeface) = Paint().apply {
        this.typeface = typeface
        textSize = 100f
    }.measureText(text)
}
