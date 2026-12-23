package com.ta7weel.source.api

/** Finds a name for a file in its address, for as long as the server has not given a better one. */
object LinkNames {
    /** Names that the lists of parts of a stream have everywhere, and that say nothing about it. */
    private val meaningless =
        setOf("index", "master", "manifest", "playlist", "main", "stream", "prog_index", "chunklist")
    private val streamEndings = setOf("m3u8", "mpd")
    private val codes = Regex("(?:%[0-9A-Fa-f]{2})+")

    /** The last part of the path with its percent signs resolved, or null when there is none. Not cleaned. */
    fun fileName(address: String): String? {
        val path = address.substringAfter("://").substringBefore('#').substringBefore('?').substringAfter('/', "")
        val parts = path.split('/').map { decode(it.substringBefore(';')) }.filter(String::isNotBlank)
        val last = parts.lastOrNull() ?: return null
        val base = last.substringBeforeLast('.')
        val isStream = last.substringAfterLast('.', "").lowercase() in streamEndings
        return if (isStream && base.lowercase() in meaningless && parts.size > 1) parts[parts.size - 2] else last
    }

    /** The name of the file, or of the site when the address has none. */
    fun of(link: Link): String = fileName(link.address) ?: link.host

    /** Leaves everything that is not a correct code as it is. */
    private fun decode(text: String): String = codes.replace(text) { match ->
        val bytes = match.value.drop(1).split('%').map { it.toInt(radix = 16).toByte() }.toByteArray()
        bytes.decodeToString().takeIf { '\uFFFD' !in it } ?: match.value
    }
}
