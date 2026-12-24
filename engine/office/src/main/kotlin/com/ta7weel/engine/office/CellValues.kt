package com.ta7weel.engine.office

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/** What the number of a cell means. Excel stores dates and times as numbers, and only the look tells them apart. */
internal sealed interface CellKind {
    data object Number : CellKind
    data object Date : CellKind
    data object Time : CellKind
    data object DateTime : CellKind

    /** Hours that go on after 24, as for the length of a film. */
    data object Duration : CellKind
    data object Percent : CellKind

    /** Such as a postal code, where the zeros in front count. */
    data class Padded(val digits: Int) : CellKind

    companion object {
        private const val MOST_CHARACTERS = 1_000
        private val quoted = Regex("\"[^\"]*\"|\\\\.|_.|\\*.")
        private val elapsed = Regex("\\[(h+|m+|s+)]", RegexOption.IGNORE_CASE)
        private val bracketed = Regex("\\[[^]]*]")
        private val halfDay = Regex("AM/PM|A/P", RegexOption.IGNORE_CASE)

        /** The formats that have a number and no text, because every Excel knows them. */
        fun ofBuiltIn(id: Int): CellKind = when (id) {
            9, 10 -> Percent
            in 14..17, in 27..31, in 34..36, in 50..58 -> Date
            in 18..21, 32, 33, 45, 47 -> Time
            22 -> DateTime
            46 -> Duration
            else -> Number
        }

        fun of(format: String): CellKind {
            // The parts after it are for negative numbers, zero and text. Excel allows 255 characters.
            val text = format.take(MOST_CHARACTERS).replace(quoted, "").substringBefore(';')
            if (elapsed.containsMatchIn(text)) return Duration
            val hasHalfDay = halfDay.containsMatchIn(text)
            val signs = text.replace(bracketed, "").replace(halfDay, "").lowercase()
            if (signs.trim() in setOf("general", "standard", "@")) return Number
            if ('%' in signs) return Percent
            if (signs.isNotEmpty() &&
                signs.all { it == '0' }
            ) {
                return if (signs.length > 1) Padded(signs.length) else Number
            }
            // An m is a month, or a minute beside hours and seconds.
            val hasTime = hasHalfDay || 'h' in signs || 's' in signs
            val hasDate = 'y' in signs || 'd' in signs || "mmm" in signs || ('m' in signs && !hasTime)
            return when {
                // Such as 0.00E+00 or a word in another language.
                signs.any { it == '0' || it == '#' || it == '?' } && !hasTime -> Number

                hasDate && hasTime -> DateTime

                hasDate -> Date

                hasTime -> Time

                else -> Number
            }
        }
    }
}

/** Writes values so that people and other programs read them alike: `2026-07-15`, `14:30:00`, `1250.5`. */
internal object CellValues {
    private val digits = MathContext(15, RoundingMode.HALF_UP)
    private val dateTime = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private val secondsOfDay = BigDecimal(86_400)
    private const val LAST_DAY = 2_958_465L

    /** [is1904] for files of old Mac versions, which count the days from another year. */
    fun show(value: String, kind: CellKind, is1904: Boolean = false): String {
        val number = parse(value) ?: return value
        return when (kind) {
            CellKind.Number -> plain(number)

            CellKind.Percent -> plain(number.movePointRight(2)) + "%"

            is CellKind.Padded -> if (number.signum() >= 0 && number.stripTrailingZeros().scale() <= 0) {
                number.toBigInteger().toString().padStart(kind.digits, '0')
            } else {
                plain(number)
            }

            CellKind.Duration -> duration(number)

            CellKind.Date, CellKind.Time, CellKind.DateTime -> moment(number, kind, is1904) ?: plain(number)
        }
    }

    /** Null for what is no number, and for one that would fill pages with zeros. */
    private fun parse(value: String): BigDecimal? {
        if (value.length > 400) return null
        return value.trim().toBigDecimalOrNull()?.takeIf {
            it.signum() == 0 || it.precision() - it.scale() in -400..400
        }
    }

    /** Computers store 0.3 as 0.30000000000000004. Excel shows 15 digits as well. */
    fun plain(number: BigDecimal): String {
        if (number.signum() == 0) return "0"
        val rounded = number.round(digits).stripTrailingZeros()
        val size = rounded.precision() - rounded.scale()
        return if (size in -9..21) rounded.toPlainString() else rounded.toString()
    }

    fun number(value: String): String = parse(value)?.let(::plain) ?: value

    private fun seconds(number: BigDecimal) = number.multiply(secondsOfDay).setScale(0, RoundingMode.HALF_UP)

    private fun duration(number: BigDecimal): String {
        val seconds = seconds(number.abs()).toBigInteger()
        if (seconds.bitLength() > 62) return plain(number)
        val sign = if (number.signum() < 0) "-" else ""
        return sign + clock(seconds.toLong())
    }

    fun clock(seconds: Long): String {
        fun two(value: Long) = value.toString().padStart(2, '0')
        return "${two(seconds / 3600)}:${two(seconds / 60 % 60)}:${two(seconds % 60)}"
    }

    private fun moment(number: BigDecimal, kind: CellKind, is1904: Boolean): String? {
        if (number.signum() < 0 || number > BigDecimal(LAST_DAY + 1)) return null
        val all = seconds(number).toLong()
        val day = if (kind == CellKind.Date) number.toLong() else all / 86_400
        if (day > LAST_DAY) return null
        val clock = clock(all % 86_400)
        if (kind == CellKind.Time) return clock
        val date = when {
            is1904 -> LocalDate.of(1904, 1, 1).plusDays(day).toString()

            // Excel believes that 1900 had a 29th of February, as an older program did.
            day == 60L -> "1900-02-29"

            day < 60 -> LocalDate.of(1899, 12, 31).plusDays(day).toString()

            else -> LocalDate.of(1899, 12, 30).plusDays(day).toString()
        }
        return if (kind == CellKind.Date) date else "$date $clock"
    }

    /** `2026-07-15T14:30:00.000` becomes `2026-07-15 14:30:00`. */
    fun isoDate(value: String): String {
        val text = value.trim().substringBefore('.').removeSuffix("Z")
        return try {
            if ('T' in text) LocalDateTime.parse(text).format(dateTime) else LocalDate.parse(text).toString()
        } catch (_: DateTimeParseException) {
            value
        }
    }

    private val period = Regex("(-?)P(?:(\\d{1,9})D)?T?(?:(\\d{1,9})H)?(?:(\\d{1,9})M)?(?:(\\d{1,9})(?:[.,]\\d*)?S)?")

    /** `PT14H30M00S` becomes `14:30:00`. */
    fun isoTime(value: String): String {
        val (sign, days, hours, minutes, seconds) = period.matchEntire(value.trim())?.destructured ?: return value
        fun number(text: String) = text.ifEmpty { "0" }.toLong()
        return sign + clock(number(days) * 86_400 + number(hours) * 3600 + number(minutes) * 60 + number(seconds))
    }
}
