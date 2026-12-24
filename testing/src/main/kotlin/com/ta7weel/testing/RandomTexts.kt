package com.ta7weel.testing

import kotlin.random.Random

/** Texts and bytes that try to be misunderstood. */
object RandomTexts {
    private val odd = listOf(
        "\u0000", "\u0001", "\t", "\n", "\r", " ", "\u00A0", "\u00AD", "\u061C", "\u200B", "\u200D", "\u200E", "\u200F",
        "\u202E", "\u2066", "\u2069", "\u3000", "\uFEFF", "\uFFFD", "\uFFFF", "\uD83D", "\uDE00", "😀", "\u0301",
        "ß", "İ", "ı", "ſ", "K", "ء", "تحويل", "؟", "،", "٣", "日", "。", "．", "｡", "／", "＠", "：", "%", "%2", "%2F",
        "%00", "%C3", "%zz", "\\", "/", "//", "..", ".", ":", ";", "@", "?", "#", "&", "=", "+", "-", "_", "~", "*",
        "(", ")", "[", "]", "{", "}", "<", ">", "\"", "'", "`", "|", "^", ",", "!", "$", "0", "1", "9", "a", "Z"
    )

    fun <T> Random.pick(from: List<T>): T = from[nextInt(from.size)]

    /** True in one of [times] cases. */
    fun Random.oneIn(times: Int) = nextInt(times) == 0

    /** Up to [most] pieces. Sometimes one of them comes very often. */
    fun any(random: Random, most: Int): String = buildString {
        repeat(random.nextInt(most + 1)) {
            val piece = when (random.nextInt(4)) {
                0 -> random.nextInt(0x10000).toChar().toString()
                1 -> random.nextInt(0x20, 0x7F).toChar().toString()
                else -> random.pick(odd)
            }
            append(if (random.oneIn(400)) piece.repeat(random.nextInt(2, 5_000)) else piece)
        }
    }

    /** The same text with a few pieces added, taken out, doubled or replaced. */
    fun changed(text: String, random: Random, most: Int): String {
        val result = StringBuilder(text)
        repeat(random.nextInt(1, most + 1)) {
            val at = random.nextInt(result.length + 1)
            val end = (at + random.nextInt(1, 12)).coerceAtMost(result.length)
            when (random.nextInt(5)) {
                0 -> result.insert(at, any(random, 3))
                1 -> result.delete(at, end)
                2 -> result.insert(at, result.substring(at, end))
                3 -> result.replace(at, end, any(random, 3))
                else -> if (at < result.length) result.setCharAt(at, result[random.nextInt(result.length)])
            }
        }
        return result.toString()
    }

    private val sizes = byteArrayOf(0, 1, 0x7F, -0x80, -1)

    /** The same bytes with a few of them changed, moved, or left out. */
    fun changed(content: ByteArray, random: Random, most: Int): ByteArray {
        var result = content.copyOf()
        repeat(random.nextInt(1, most + 1)) {
            if (result.isEmpty()) return result
            val at = random.nextInt(result.size)
            val length = random.nextInt(1, 40).coerceAtMost(result.size - at)
            when (random.nextInt(7)) {
                0 -> result[at] = random.nextInt(256).toByte()

                1 -> result[at] = "<>&\"0-/ "[random.nextInt(8)].code.toByte()

                // Often the size of something.
                2 -> result.fill(sizes[random.nextInt(sizes.size)], at, at + length.coerceAtMost(8))

                3 -> result = result.copyOfRange(0, at) + result.copyOfRange(at + length, result.size)

                4 -> result = result.copyOfRange(0, at + length) + result.copyOfRange(at, result.size)

                5 -> if (random.oneIn(10)) result = result.copyOf(at)

                // Something from another place takes its place.
                else -> {
                    val from = random.nextInt(result.size - length + 1)
                    result.copyInto(result, at, from, from + length)
                }
            }
        }
        return result
    }
}
