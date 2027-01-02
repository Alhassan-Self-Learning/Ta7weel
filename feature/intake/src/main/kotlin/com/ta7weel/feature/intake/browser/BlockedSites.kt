package com.ta7weel.feature.intake.browser

import android.content.Context
import com.ta7weel.source.api.Link

/**
 * Sites of advertisements and trackers, which pages do not get to load. The list comes with the app and is made by
 * `blocklist/make_list.py`. Nothing is asked about it on the internet.
 */
internal class BlockedSites private constructor(
    /** The names as numbers and in order. As texts, they would take ten times the memory. */
    private val names: LongArray,
    /** What is loaded all the same: the beginning of the address after the name, and the pages it is for. */
    private val needed: Map<String, List<Exception>>
) {
    private class Exception(val path: String, val pages: Set<String>)

    /** A site may always load its own parts, because then somebody has opened it. */
    fun blocks(target: Link, page: Link?): Boolean {
        val blocked = upwards(target.host).find { names.binarySearch(number(it)) >= 0 } ?: return false
        if (page != null && blocked in upwards(page.host)) return false
        return upwards(target.host).none { name -> needed[name].orEmpty().any { isNeeded(it, target, page) } }
    }

    private fun isNeeded(exception: Exception, target: Link, page: Link?) = when {
        exception.pages.isNotEmpty() -> page != null && upwards(page.host).any { it in exception.pages }
        else -> target.address.substringAfter("://").removePrefix(target.host).startsWith(exception.path)
    }

    companion object {
        private const val FILE = "blocked-sites.txt"

        /** Takes a moment, so not on the main thread. */
        fun load(context: Context): BlockedSites = context.assets.open(FILE).bufferedReader().useLines(::read)

        fun read(lines: Sequence<String>): BlockedSites {
            val names = ArrayList<Long>()
            val needed = HashMap<String, MutableList<Exception>>()
            lines.forEach { line ->
                if (line.startsWith("+ ")) {
                    val parts = line.drop(2).split(' ')
                    val name = parts[0].substringBefore('/')
                    needed.getOrPut(name, ::ArrayList) +=
                        Exception(parts[0].removePrefix(name), parts.drop(1).toSet())
                } else if (!line.startsWith("#")) {
                    names += number(line)
                }
            }
            return BlockedSites(names.toLongArray().apply { sort() }, needed)
        }

        /** `a.b.org`, then `b.org`, then `org`. */
        private fun upwards(host: String) = generateSequence(host) { it.substringAfter('.', "").ifEmpty { null } }

        /** FNV-1a. With 64 bits, two names out of these ten thousands do not meet. */
        private fun number(name: String) = name.fold(-0x340d631b7bdddcdbL) { sum, char ->
            (sum xor char.code.toLong()) * 0x100000001b3L
        }
    }
}
