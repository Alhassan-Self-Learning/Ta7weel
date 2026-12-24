package com.ta7weel.testing

import com.ta7weel.testing.RandomTexts.oneIn
import com.ta7weel.testing.RandomTexts.pick
import kotlin.random.Random

/** Shared texts with an address inside, most of them made to look like another address than they are. */
class RandomLinks(private val hosts: List<String>) {
    private val schemes = listOf(
        "https://", "https://", "https://", "https://", "http://", "HTTPS://", "hTtP://", "https:/", "https:",
        "http:\\\\", "https:///", "//", "ftp://", "https://https://", "www.", "", "javascript://", "file://",
        "content://", "intent://"
    )
    private val before = listOf("www.", "m.", "a.b.", "-", "_", ".", "xn--", "not", "0.", "WWW.", "%77ww.", "ｗｗｗ.")
    private val after = listOf(
        ".", "..", ".example.org", ".evil", ".local", ".home.arpa", "%2e", "%00", "\\", "\\@example.org",
        "@example.org",
        ":80", ":443", ":0", ":65535", ":65536", ":99999999999", ":", ":8a", "。", "．com"
    )
    private val addresses = listOf(
        "127.0.0.1", "127.1", "0x7f.0.0.1", "2130706433", "0177.0.0.1", "017700000001", "[::1]", "[::ffff:127.0.0.1]",
        "[::1", "192.168.1.1", "10.0.0.1", "169.254.169.254", "100.64.0.1", "0.0.0.0", "8.8.8.8", "256.1.1.1", "1.2.3",
        "1.2.3.4.5", "１２７.0.0.1", "127。0。0。1", "localhost", "printer.local", "example.org", "a.co", "com",
        "مثال.إختبار",
        "straße.de", "xn--strae-oqa.de", "xn--", "xn--a.com", "bücher.example", "a_b.example", "a..b", "-a.example",
        "😀.la"
    )
    private val users = listOf("user@", "user:word@", "youtube.com@", "youtube.com\\@", "youtube.com%5C@", "@", ":@")
    private val paths = listOf(
        "", "/", "/a.mp4", "/watch?v=a", "?a=b", "#a", "/a/../b", "/%2e%2e/a", "/a b", "/a?u=https://example.org/b.mp4",
        "/(a)", "/a)", "/%D8%AA.mp3", "/%zz", "/;a=b", "/@user/video/1", "/a\\b", "/index.m3u8", "//example.org/a"
    )
    private val words = listOf(
        "", " ", "\n", "Look: ", "شاهد هذا ", "(", ")", "\"", "“", "”", "<", ">", ".", "،", "\u202B", "\u200F",
        "\u2068", "…",
        "https://example.org ", "www.", "youtu.be ", "'", "*", "\u0000"
    )

    fun text(random: Random): String {
        if (random.oneIn(20)) return RandomTexts.any(random, 60)
        val text = random.pick(words) + address(random) + random.pick(words) +
            if (random.oneIn(4)) address(random) + random.pick(words) else ""
        return if (random.oneIn(3)) RandomTexts.changed(text, random, 4) else text
    }

    private fun address(random: Random): String = buildString {
        append(random.pick(schemes))
        if (random.oneIn(10)) append(random.pick(users))
        if (random.oneIn(4)) append(random.pick(before))
        append(host(random))
        if (random.oneIn(4)) append(random.pick(after))
        append(random.pick(paths))
        if (random.oneIn(10)) append(RandomTexts.any(random, 20))
        if (random.oneIn(2_000)) append("a".repeat(random.nextInt(10_000)))
    }

    private fun host(random: Random): String {
        val host = if (random.oneIn(3)) random.pick(addresses) else random.pick(hosts)
        val at = random.nextInt(host.length)
        val letter = host[at]
        return when (random.nextInt(8)) {
            0 -> host.uppercase()

            1 -> host.replace('.', random.pick(listOf('。', '．', '｡', ',', '/')))

            // The wide forms of letters and digits, which mean the same in a host.
            2 -> host.map { if (it in '0'..'z') it + 0xFEE0 else it }.joinToString("")

            3 -> host.replaceRange(at, at + 1, "%" + letter.code.toString(16))

            4 -> host.replaceRange(
                at,
                at,
                random.pick(listOf("\u200B", "\u00AD", "\u2060", "\uFEFF", "\u200D", "\u0301"))
            )

            else -> host
        }
    }
}
