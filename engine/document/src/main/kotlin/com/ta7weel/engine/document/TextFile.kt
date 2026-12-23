package com.ta7weel.engine.document

import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.ErrorCode
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** Turns the bytes of a text file into text, whatever program and year it comes from. */
internal object TextFile {
    /** About ten thousand pages. */
    const val MOST_BYTES = 20_000_000L

    fun decode(bytes: ByteArray, named: Charset? = null): String {
        if (bytes.size > MOST_BYTES) throw FileProblem(ErrorCode.TooLarge, "${bytes.size} bytes of text")
        val text = marked(bytes) ?: strict(bytes, Charsets.UTF_8) ?: String(bytes, named ?: guess(bytes))
        return text.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n').replace("\u0000", "")
    }

    /** Some programs write which encoding they used into the first bytes. */
    private fun marked(bytes: ByteArray): String? = when {
        bytes.startsWith(0xFF, 0xFE) -> String(bytes, Charsets.UTF_16LE)
        bytes.startsWith(0xFE, 0xFF) -> String(bytes, Charsets.UTF_16BE)
        else -> null
    }

    private fun strict(bytes: ByteArray, charset: Charset): String? = try {
        charset.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: CharacterCodingException) {
        null
    }

    /**
     * Before UTF-8, Windows wrote Arabic and Western text with the same bytes. In Arabic nearly every letter is one of
     * the upper 128, and in French or German only a few are.
     */
    private fun guess(bytes: ByteArray): Charset {
        val upper = bytes.count { it < 0 }
        val latin = bytes.count { it in 'a'.code..'z'.code || it in 'A'.code..'Z'.code }
        return Charset.forName(if (upper * 2 > latin) "windows-1256" else "windows-1252")
    }

    private fun ByteArray.startsWith(vararg start: Int) =
        size >= start.size && start.indices.all { this[it].toInt() and 0xFF == start[it] }

    private val charsetName = Regex("charset\\s*=\\s*[\"']?\\s*([\\w-]+)", RegexOption.IGNORE_CASE)

    /** What a web page says about itself. */
    fun namedInHtml(bytes: ByteArray): Charset? {
        val head = String(bytes, 0, minOf(bytes.size, 2048), Charsets.ISO_8859_1)
        val name = charsetName.find(head)?.groupValues?.get(1) ?: return null
        return try {
            Charset.forName(name)
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
