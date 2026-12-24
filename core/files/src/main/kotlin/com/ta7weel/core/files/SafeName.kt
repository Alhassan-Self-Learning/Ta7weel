package com.ta7weel.core.files

import com.ta7weel.core.model.FileFormat
import java.text.BreakIterator
import java.text.Normalizer

/**
 * Makes file names that every phone can store, out of names that anyone could have written.
 *
 * Names come from other apps and from servers, so they are treated as hostile. They are only ever text to show
 * and to save under. No path is built from them.
 */
object SafeName {
    const val MAX_CHARACTERS = 120

    /**
     * Android allows 255 bytes. While a file is being saved it puts up to 20 bytes in front of the name.
     * An Arabic letter takes 2 bytes and an emoji 4 or more, so the limit on characters is not enough.
     */
    internal const val MAX_BYTES = 225

    /** The same in both languages, for a name that has nothing usable in it. */
    private const val FALLBACK = "Ta7weel"
    private const val ILLEGAL = "\"*/:<>?\\|"
    private val spaces = Regex("\\s+")

    /** The name as text that is safe to show and to store, with its extension. */
    fun clean(raw: String?): String {
        val parts = split(tidy(raw.orEmpty()))
        return fit(parts.base, "", parts.extension)
    }

    /** `original name (preset).ext` */
    fun forOutput(original: String, preset: String?, format: FileFormat): String {
        val label = preset?.let { shorten(tidy(it), MAX_LABEL_CHARACTERS, MAX_LABEL_BYTES) }.orEmpty()
        val suffix = if (label.isEmpty()) "" else " ($label)"
        return fit(split(tidy(original)).base, suffix, ".${format.extension}")
    }

    /** What the user typed as the new name of a file. The ending stays, because it says what is in the file. */
    fun renamed(typed: String, current: String): String? {
        val base = split(tidy(typed)).base
        val extension = split(current).extension
        return if (base.isEmpty()) null else fit(base.removeSuffix(extension), "", extension)
    }

    /** The part of a name that the user can change. */
    fun baseOf(name: String): String = split(name).base

    /** Adds the first free number when [name] is taken: `photo.jpg`, `photo (1).jpg`, `photo (2).jpg`. */
    internal fun firstFree(name: String, from: Int = 0, isTaken: (String) -> Boolean): String =
        generateSequence(from) { it + 1 }.map { numbered(name, it) }.first { !isTaken(it) }

    private fun numbered(name: String, number: Int): String {
        if (number == 0) return name
        // After the last dot of `1. A long sentence` stands no extension.
        val extension = extensionOf(name).takeIf { it.length <= LONGEST_EXTENSION }.orEmpty()
        return fit(name.removeSuffix(extension), " ($number)", extension)
    }

    private class Parts(val base: String, val extension: String)

    /** Only a known extension is split off, so that `Chapter 1.5` stays whole. */
    private fun split(name: String): Parts {
        if (FileFormat.fromName(name) == null) return Parts(name, "")
        val extension = extensionOf(name)
        return Parts(name.removeSuffix(extension), extension)
    }

    private fun extensionOf(name: String): String = name.lastIndexOf('.').let { if (it < 0) "" else name.substring(it) }

    private fun tidy(raw: String): String {
        val folders = raw.split('/', '\\').filterNot { part -> part.isBlank() || part.all { it == '.' || it == ' ' } }
        val text = StringBuilder()
        folders.joinToString("_").codePoints().forEach { point ->
            when {
                isInvisible(point) || Character.getType(point) == Character.SURROGATE.toInt() -> Unit

                Character.isISOControl(point) || Character.isWhitespace(point) || Character.isSpaceChar(point) ->
                    text.append(' ')

                point < 128 && point.toChar() in ILLEGAL -> text.append('_')

                else -> text.appendCodePoint(point)
            }
        }
        // A dot in front hides a file. Dots and spaces at the end are dropped by some storage, such as SD cards.
        return Normalizer.normalize(
            text,
            Normalizer.Form.NFC
        ).replace(spaces, " ").trimStart(' ', '.').trimEnd(' ', '.')
    }

    /**
     * Characters that show nothing but can reverse a name or make two names look the same.
     * The two joiners stay, because Persian words and many emoji need them.
     */
    private fun isInvisible(point: Int) = when (point) {
        0x00AD, 0x061C, 0x180E, 0x200B, 0x200E, 0x200F, 0xFEFF -> true
        in 0x202A..0x202E, in 0x2060..0x206F, in 0xFFF9..0xFFFB -> true
        else -> false
    }

    /** Shortens [base] until everything fits. The suffix and extension are always whole. */
    private fun fit(base: String, suffix: String, extension: String): String {
        val end = suffix + extension
        val short = shorten(base, MAX_CHARACTERS - end.length, MAX_BYTES - end.encodeToByteArray().size)
        return short.ifEmpty { FALLBACK } + end
    }

    /** Cuts between whole visible characters, never inside an emoji or between a letter and its marks. */
    private fun shorten(text: String, characters: Int, bytes: Int): String {
        if (text.length <= characters && text.encodeToByteArray().size <= bytes) return text
        val breaks = BreakIterator.getCharacterInstance().apply { setText(text) }
        var end = 0
        var size = 0
        while (true) {
            val next = breaks.next()
            if (next == BreakIterator.DONE || next > characters) break
            size += text.substring(end, next).encodeToByteArray().size
            if (size > bytes) break
            end = next
        }
        return text.substring(0, end).trimEnd(' ', '.')
    }

    private const val LONGEST_EXTENSION = 10
    private const val MAX_LABEL_CHARACTERS = 40
    private const val MAX_LABEL_BYTES = 90
}
