package com.ta7weel.core.designsystem.format

import android.icu.text.DateFormat
import android.icu.text.DecimalFormatSymbols
import android.icu.text.MeasureFormat
import android.icu.text.NumberFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.icu.util.TimeZone
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Date
import java.util.Locale

/**
 * Sizes, percentages and times in the language on screen.
 *
 * Arabic uses the digits 0 to 9. They have one fixed width in IBM Plex, so progress does not jitter,
 * and they match format names such as MP4. The digits ٠ to ٩ have different widths in the same font.
 */
class ValueFormatter(locale: Locale) {
    private val locale: Locale = Locale.Builder().setLocale(locale).setUnicodeLocaleKeyword("nu", "latn").build()

    fun count(value: Int): String = NumberFormat.getIntegerInstance(locale).format(value)

    /** The lines of a video, such as 1080. Nobody writes a sign for the thousands there. */
    fun lines(value: Int): String =
        NumberFormat.getIntegerInstance(locale).apply { isGroupingUsed = false }.format(value)

    /** With one digit after the point, or none when it is zero. */
    fun decimal(value: Double): String =
        NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 1 }.format(value)

    /** [value] is from 0 to 100. */
    fun percent(value: Int): String = NumberFormat.getPercentInstance(locale).format(value / 100.0)

    /** Decimal units, the same as Android's own storage screens. */
    fun fileSize(bytes: Long): String {
        var value = bytes.toDouble()
        var unit = 0
        while (value >= STEP && unit < SIZE_UNITS.lastIndex) {
            value /= STEP
            unit++
        }
        val number = NumberFormat.getInstance(locale).apply {
            maximumFractionDigits = if (unit < 2 || value >= 100) 0 else 1
        }
        return MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.SHORT, number)
            .format(Measure(value, SIZE_UNITS[unit]))
    }

    /** A length such as 3:05 or 1:02:09. */
    fun duration(totalSeconds: Long): String {
        val hours = totalSeconds / 3600
        val minutes = totalSeconds / 60 % 60
        val seconds = totalSeconds % 60
        return if (hours > 0) {
            String.format(locale, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(locale, "%d:%02d", minutes, seconds)
        }
    }

    /** The same with tenths of a second, such as 0:12.3, to say where a video is cut. */
    fun exactDuration(millis: Long): String {
        val tenths = millis / 100
        val separator = DecimalFormatSymbols.getInstance(locale).decimalSeparator
        return duration(tenths / 10) + separator + String.format(locale, "%d", tenths % 10)
    }

    /** Such as November 2026. [time] is in milliseconds since 1970. */
    fun month(time: Long): String = date("yMMMM", time)

    /** Such as 23 December 2026. */
    fun day(time: Long): String = date("yMMMMd", time)

    private fun date(parts: String, time: Long): String =
        DateFormat.getInstanceForSkeleton(parts, locale).format(Date(time))

    /** A day such as 23 Dec 2026. */
    fun date(day: LocalDate): String = DateFormat.getDateInstance(DateFormat.MEDIUM, locale)
        .apply { timeZone = TimeZone.GMT_ZONE }
        .format(Date(day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()))

    private companion object {
        const val STEP = 1000.0
        val SIZE_UNITS = listOf(
            MeasureUnit.BYTE,
            MeasureUnit.KILOBYTE,
            MeasureUnit.MEGABYTE,
            MeasureUnit.GIGABYTE,
            MeasureUnit.TERABYTE
        )
    }
}

@Composable
fun rememberValueFormatter(): ValueFormatter {
    val locale = LocalConfiguration.current.locales[0]
    return remember(locale) { ValueFormatter(locale) }
}
