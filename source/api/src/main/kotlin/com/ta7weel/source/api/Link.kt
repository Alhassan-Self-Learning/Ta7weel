package com.ta7weel.source.api

import com.ta7weel.core.network.PublicAddress
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * A complete web address. Reading one never contacts anything.
 *
 * [host] is what decides the route, so there must be only one way to read it. Anything that two programs could
 * read differently, such as `https://youtube.com\@example.org`, is not a link here.
 */
class Link private constructor(
    /** The address with its host in plain lower case. */
    val address: String,
    /** In lower case and in ASCII, without a dot at the end. */
    val host: String,
    val isSecure: Boolean
) {
    override fun equals(other: Any?) = other is Link && other.address == address

    override fun hashCode() = address.hashCode()

    override fun toString() = address

    companion object {
        /** Signed links are long, but nothing useful is longer than this. */
        internal const val MAX_LENGTH = 8 * 1024
        private const val HIGHEST_PORT = 65_535
        private val start = Regex("(https?)://", RegexOption.IGNORE_CASE)
        private val label = Regex("[a-z0-9_]([a-z0-9_-]*[a-z0-9_])?")

        /** Null when [text] as a whole is not a complete `http` or `https` address. */
        fun parse(text: String): Link? {
            val scheme = start.matchAt(text, 0)
            if (scheme == null || text.length > MAX_LENGTH || text.any(::isForbidden)) return null
            val name = scheme.groupValues[1].lowercase()
            // There is an old form of the letter s that counts as one here, and nowhere else.
            if (name != "http" && name != "https") return null
            val rest = text.substring(scheme.range.last + 1)
            val authority = rest.takeWhile { it != '/' && it != '?' && it != '#' }
            // A name in front of the host is a password or a trick. Both are refused.
            if ('@' in authority) return null
            val port = authority.substringAfter(':', "")
            if (':' in authority && !isPort(port)) return null
            val host = readHost(authority.substringBefore(':')) ?: return null
            val end = (if (port.isEmpty()) "" else ":$port") + rest.substring(authority.length)
            return Link("$name://$host$end", host, isSecure = name == "https")
        }

        private fun isForbidden(char: Char) = char.isWhitespace() || char.isISOControl() || char == '\\'

        private fun isPort(text: String) =
            text.length in 1..5 && text.all { it in '0'..'9' } && text.toInt() in 1..HIGHEST_PORT

        /**
         * Read by the same code that would contact it. Two readers can disagree about letters outside of ASCII, and
         * then the route would be chosen for one host and the request sent to another.
         *
         * Addresses in brackets (IPv6) are refused as well. Nobody shares a file that way.
         */
        private fun readHost(raw: String): String? {
            // A letter can also be written with a percent sign, and only some programs know that.
            if ('%' in raw) return null
            val ascii = hostAsContacted(raw) ?: return null
            // Some letters have a form in ASCII that nobody reads back.
            if (hostAsContacted(ascii) != ascii) return null
            val labels = ascii.split('.')
            val isName = ascii.length <= 253 && labels.all { it.length <= 63 && label.matches(it) }
            return when {
                !isName -> null

                // Some programs read `127.1` and `0x7f.1` as numbers. Only the usual form is accepted.
                labels.last().first().isDigit() -> ascii.takeIf { IpAddress.parse(it) != null }

                labels.size > 1 || ascii == LOCALHOST -> ascii

                else -> null
            }
        }

        private fun hostAsContacted(raw: String) = "http://$raw/".toHttpUrlOrNull()?.host?.removeSuffix(".")

        internal const val LOCALHOST = "localhost"
    }
}

/** The four numbers of an address such as `192.168.1.1`. */
internal class IpAddress private constructor(private val parts: List<Int>) {
    /** Everything that is not a public address of one computer on the internet. */
    val isPrivate: Boolean get() = !PublicAddress.isPublic(ByteArray(parts.size) { parts[it].toByte() })

    companion object {
        private val number = Regex("0|[1-9][0-9]{0,2}")

        fun parse(host: String): IpAddress? {
            val parts = host.split('.')
            if (parts.size != 4 || !parts.all(number::matches)) return null
            return IpAddress(parts.map(String::toInt)).takeIf { parts.all { it.toInt() <= 255 } }
        }
    }
}
