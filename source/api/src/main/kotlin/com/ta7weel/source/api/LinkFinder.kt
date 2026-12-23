package com.ta7weel.source.api

/** Finds the link in a text that was shared or pasted. Many apps put a sentence around it. */
object LinkFinder {
    sealed interface Result {
        data class Found(val link: Link) : Result

        /** Something in the text wants to be a web address, but it is not a complete one. */
        data object Broken : Result

        data object None : Result
    }

    /** Another app decides how much text it sends. A link that matters is not this far down. */
    private const val MAX_TEXT = 100_000
    private val withScheme = Regex("https?:/[^\\s<>\"`{}|]*", RegexOption.IGNORE_CASE)
    private val withoutScheme = Regex("[^\\s<>\"`{}|]+")
    private val www = Regex("www\\.", RegexOption.IGNORE_CASE)
    private const val CLOSERS = ".,;:!?'*_~…،؛؟۔»“”‘’"
    private val pairs = mapOf(')' to '(', ']' to '[')

    /** The first valid address wins, also when a broken one comes before it. */
    fun find(text: String): Result {
        // Marks that show nothing. Some apps put them around a link, and then it would not be recognised.
        val clean = text.take(MAX_TEXT).filterNot(::isInvisible)
        val candidates = withScheme.findAll(clean).map { trim(it.value) }.toList()
        val link = candidates.firstNotNullOfOrNull(Link::parse) ?: bare(clean)
        return when {
            link != null -> Result.Found(link)
            candidates.isNotEmpty() || withoutScheme.findAll(clean).any { www.matchesAt(it.value, 0) } -> Result.Broken
            else -> Result.None
        }
    }

    /**
     * `www.example.org/a.mp4` or `example.org/a.mp4`, the way people type them. Without a path or `www.` it could
     * just as well be the name of a file, such as `notes.txt`.
     */
    private fun bare(text: String): Link? {
        val words = withoutScheme.findAll(text).map { trim(it.value) }
        val typed = text.trim().takeIf { it.isNotEmpty() && it.none(Char::isWhitespace) && '/' in it }
        // Another scheme in front, such as `ftp:`, makes the result invalid.
        return (words.filter { www.matchesAt(it, 0) } + listOfNotNull(typed))
            .firstNotNullOfOrNull { Link.parse("https://$it") }
    }

    /** Takes off what belongs to the sentence. A bracket stays when it was opened inside the link. */
    private fun trim(link: String): String {
        // How many more brackets are closed than opened. Counted once, because the text can be very long.
        val open = pairs.mapValues { (closer, opener) -> link.count { it == closer } - link.count { it == opener } }
            .toMutableMap()
        var end = link.length
        while (end > 0) {
            val last = link[end - 1]
            val tooMany = open[last] ?: 0
            if (last !in CLOSERS && tooMany <= 0) break
            if (tooMany > 0) open[last] = tooMany - 1
            end--
        }
        return link.take(end)
    }

    private fun isInvisible(char: Char) = when (char) {
        '\u00AD', '\u061C', '\u200B', '\u200E', '\u200F', '\uFEFF' -> true
        in '\u202A'..'\u202E', in '\u2060'..'\u206F' -> true
        else -> false
    }
}
