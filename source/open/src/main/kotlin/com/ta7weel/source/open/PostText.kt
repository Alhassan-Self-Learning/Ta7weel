package com.ta7weel.source.open

import android.text.Html
import com.ta7weel.core.model.FileFormat

/** Turns what platforms and authors write into short plain text. */
internal object PostText {
    private const val MAX_TITLE = 200
    private const val MAX_IN_NAME = 60
    private val spaces = Regex("\\s+")
    private val creativeCommons = Regex(
        "https?://(?:www\\.)?creativecommons\\.org/(licenses|publicdomain)/([a-z+-]+)/([0-9.]+)?.*",
        RegexOption.IGNORE_CASE
    )

    /** Null when nothing readable is left. Pictures in [html] are never loaded. */
    fun fromHtml(html: String?): String? = html?.let {
        line(Html.fromHtml(it, Html.FROM_HTML_MODE_COMPACT).toString().replace("\uFFFC", ""))
    }

    /** One line of a reasonable length. */
    fun line(text: String?): String? = text?.replace(spaces, " ")?.trim()?.let { shorten(it, MAX_TITLE) }
        ?.ifEmpty { null }

    /** `Author - what it says 2.jpg`. The number is only there when there are more. */
    fun fileName(author: String?, text: String?, index: Int, count: Int, extension: String): String {
        val base = listOfNotNull(author, text?.let { shorten(it, MAX_IN_NAME) }).joinToString(" - ")
        val number = if (count > 1) " ${index + 1}" else ""
        return "$base$number.$extension"
    }

    /** `CC BY-SA 4.0` for an address of Creative Commons, and otherwise the text itself. */
    fun licence(text: String?): String? {
        val match = text?.trim()?.let(creativeCommons::matchEntire) ?: return line(text)
        val (group, code, version) = match.destructured
        val name = when {
            group.equals("licenses", ignoreCase = true) -> "CC ${code.uppercase()}"
            code.equals("zero", ignoreCase = true) -> "CC0"
            else -> "Public Domain Mark"
        }
        return "$name $version".trim()
    }

    /** The ending that a file of this [address] or [mimeType] should have. */
    fun extension(address: String, mimeType: String?, otherwise: FileFormat): String {
        val path = address.substringBefore('#').substringBefore('?')
        return (FileFormat.fromName(path) ?: FileFormat.fromMimeType(mimeType) ?: otherwise).extension
    }

    private fun shorten(text: String, length: Int): String {
        if (text.length <= length) return text
        val cut = text.take(length)
        return (if (' ' in cut) cut.substringBeforeLast(' ') else cut.dropLastWhile(Char::isHighSurrogate)) + "…"
    }
}

/** Documents count too, except web pages, which are what surrounds the media. */
internal fun usable(format: FileFormat?): Boolean = format != null && format != FileFormat.Html
