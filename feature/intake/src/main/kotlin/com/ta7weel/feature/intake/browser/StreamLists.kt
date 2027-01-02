package com.ta7weel.feature.intake.browser

import okhttp3.HttpUrl

/** Reads which other lists the list of a stream names. */
internal object StreamLists {
    private val attribute = Regex("URI=\"([^\"]+)\"")
    private val space = charArrayOf('\uFEFF', ' ', '\r', '\n', '\t')

    fun isHls(start: String) = start.trimStart(*space).startsWith("#EXTM3U")

    fun isDash(start: String) = start.trimStart(*space).startsWith('<') && "<MPD" in start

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
