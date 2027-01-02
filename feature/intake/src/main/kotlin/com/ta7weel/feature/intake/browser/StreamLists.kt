package com.ta7weel.feature.intake.browser

import okhttp3.HttpUrl

/** Reads which other lists the list of a stream names. */
internal object StreamLists {
    private val attribute = Regex("URI=\"([^\"]+)\"")
    private val hlsSize = Regex("^#EXT-X-STREAM-INF:.*RESOLUTION=(\\d{1,5})x(\\d{1,5})", RegexOption.MULTILINE)
    private val representation = Regex("<Representation\\b[^>]*>")
    private val width = Regex("\\bwidth=\"(\\d{1,5})\"")
    private val height = Regex("\\bheight=\"(\\d{1,5})\"")
    private val space = charArrayOf('\uFEFF', ' ', '\r', '\n', '\t')

    fun isHls(start: String) = start.trimStart(*space).startsWith("#EXTM3U")

    fun isDash(start: String) = start.trimStart(*space).startsWith('<') && "<MPD" in start

    /** The shorter sides of the pictures, the sharpest first. */
    fun qualities(list: String): List<Int> {
        val sizes = if (isHls(list)) {
            hlsSize.findAll(list).map { it.groupValues[1] to it.groupValues[2] }
        } else {
            representation.findAll(list).mapNotNull { one ->
                val width = width.find(one.value)?.groupValues?.get(1)
                val height = height.find(one.value)?.groupValues?.get(1)
                if (width != null && height != null) width to height else null
            }
        }
        return sizes.mapNotNull { (width, height) ->
            minOf(width.toIntOrNull() ?: 0, height.toIntOrNull() ?: 0).takeIf { it > 0 }
        }.distinct().sortedDescending().toList()
    }

    /** The other lists that an HLS list names. DASH has everything in one. */
    fun named(list: String, address: HttpUrl): Set<HttpUrl> {
        if (!isHls(list)) return emptySet()
        return list.lineSequence().map(String::trim).flatMap { line ->
            when {
                line.startsWith("#") -> attribute.findAll(line).map { it.groupValues[1] }
                line.isEmpty() -> emptySequence()
                else -> sequenceOf(line)
            }
        }.mapNotNull(address::resolve).toSet()
    }
}
