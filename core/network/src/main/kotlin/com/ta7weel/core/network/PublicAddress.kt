package com.ta7weel.core.network

import java.net.InetAddress

/**
 * Tells computers on the internet from everything else: the phone itself, the home network, the phone company's
 * inner network, and ranges that are kept for tests.
 */
object PublicAddress {
    private const val IPV4_BYTES = 4

    fun isPublic(address: InetAddress): Boolean = isPublic(address.address)

    /** [address] is 4 or 16 bytes long. */
    fun isPublic(address: ByteArray): Boolean {
        val parts = address.map { it.toInt() and 0xFF }
        return if (parts.size == IPV4_BYTES) isPublicIpv4(parts) else isPublicIpv6(parts)
    }

    private fun isPublicIpv4(parts: List<Int>): Boolean {
        val (first, second, third) = parts
        return when (first) {
            0, 10, 127 -> false
            100 -> second !in 64..127
            169 -> second != 254
            172 -> second !in 16..31
            192 -> !(second == 168 || (second == 0 && third in setOf(0, 2)) || (second == 88 && third == 99))
            198 -> !(second in 18..19 || (second == 51 && third == 100))
            203 -> !(second == 0 && third == 113)
            else -> first < 224
        }
    }

    private fun isPublicIpv6(parts: List<Int>): Boolean = when {
        // Mobile networks without IPv4 write an IPv4 address behind this prefix.
        parts.startsWith(0x00, 0x64, 0xFF, 0x9B) && parts.subList(4, 12).all { it == 0 } ->
            isPublicIpv4(parts.takeLast(IPV4_BYTES))

        // An older way to carry IPv4.
        parts.startsWith(0x20, 0x02) -> isPublicIpv4(parts.subList(2, 6))

        // Teredo, and the addresses of examples in books.
        parts.startsWith(0x20, 0x01, 0x00, 0x00) || parts.startsWith(0x20, 0x01, 0x0D, 0xB8) -> false

        // Everything that is public today starts with the bits 001.
        else -> parts[0] in 0x20..0x3F
    }

    private fun List<Int>.startsWith(vararg start: Int) = take(start.size) == start.toList()
}
