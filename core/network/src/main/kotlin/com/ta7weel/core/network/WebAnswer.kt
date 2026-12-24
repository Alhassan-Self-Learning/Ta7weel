package com.ta7weel.core.network

import com.ta7weel.core.model.ErrorCode
import java.net.URLDecoder
import java.nio.charset.Charset
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import okhttp3.Response

/** The part of a file that an answer holds. [total] is null when the server does not know it. */
data class ContentRange(val first: Long?, val total: Long?)

/** Reads the parts of an answer that decide what happens next. Servers write anything, so nothing here throws. */
object WebAnswer {
    /** A server that asks for more than this gets asked again after a day. */
    private val longestWait = 1.days
    private val range = Regex("bytes\\s+(?:(\\d+)-\\d+|\\*)/(\\d+|\\*)", RegexOption.IGNORE_CASE)
    private val extendedName = Regex("filename\\*\\s*=\\s*([^';]+)'[^']*'([^;]+)", RegexOption.IGNORE_CASE)
    private val quotedName = Regex("filename\\s*=\\s*\"", RegexOption.IGNORE_CASE)
    private val plainName = Regex("filename\\s*=\\s*([^\";]+)", RegexOption.IGNORE_CASE)

    /** Null when the answer is a success. */
    fun problem(response: Response, now: Long = System.currentTimeMillis()): WebProblem? =
        if (response.isSuccessful) null else problem(response.code, response.header("Retry-After"), now)

    /** What a [status] that is not a success means for the user. */
    fun problem(status: Int, retryAfter: String?, now: Long = System.currentTimeMillis()): WebProblem = when (status) {
        401, 407 -> WebProblem(ErrorCode.SignInNeeded, "The server answered $status")

        408, 425, 429, in 500..599 -> WebProblem(
            ErrorCode.ServerProblem,
            "The server answered $status",
            canRetry = true,
            retryAfter = retryAfter?.let { readWait(it, now) }
        )

        // 403 is what a signed link gives when its time is over.
        else -> WebProblem(ErrorCode.LinkExpired, "The server answered $status")
    }

    /** Seconds, or a date. */
    internal fun readWait(text: String, now: Long): Duration? {
        val value = text.trim()
        val wait = value.toLongOrNull()?.seconds ?: readDate(value)?.let { (it - now).milliseconds }
        return wait?.coerceIn(Duration.ZERO, longestWait)
    }

    private fun readDate(text: String): Long? = try {
        SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("GMT") }
            .parse(text)?.time
    } catch (_: ParseException) {
        null
    }

    fun contentRange(response: Response): ContentRange? {
        val match = range.matchEntire(response.header("Content-Range")?.trim().orEmpty()) ?: return null
        return ContentRange(match.groupValues[1].toLongOrNull(), match.groupValues[2].toLongOrNull())
    }

    /** True when the server says that this is a file to be saved, and not something to be looked at. */
    fun isAttachment(response: Response): Boolean =
        response.header("Content-Disposition")?.trim()?.startsWith("attachment", ignoreCase = true) == true

    /** The name the server gives the file. Hostile like every name, so clean it before it is shown or used. */
    fun fileName(response: Response): String? {
        val header = response.header("Content-Disposition") ?: return null
        val name =
            extendedName.find(header)?.let { decode(it.groupValues[2].trim().trim('"'), it.groupValues[1].trim()) }
                ?: quotedName.find(header)?.let { quoted(header, it.range.last + 1) }?.let(::readable)
                ?: plainName.find(header)?.let { readable(it.groupValues[1].trim()) }
        return name?.takeIf(String::isNotBlank)
    }

    /**
     * The text up to the next quote. A backslash in front of a sign keeps it as it is. Null without an end.
     *
     * Not a [Regex], because that calls itself for each sign, and a server can send enough of them to close the app.
     */
    private fun quoted(header: String, from: Int): String? {
        val text = StringBuilder()
        var index = from
        while (index < header.length) {
            when (header[index]) {
                '"' -> return text.toString()
                '\\' -> index++
            }
            header.getOrNull(index++)?.let(text::append)
        }
        return null
    }

    /**
     * Headers arrive as one character for each byte. Many servers put UTF-8 there although the standard says
     * otherwise, and some write percent signs as in an address.
     */
    private fun readable(raw: String): String {
        val text = if (raw.any { it.code in 0x80..0xFF } && raw.all { it.code <= 0xFF }) {
            val utf8 = raw.toByteArray(Charsets.ISO_8859_1).decodeToString()
            if ('\uFFFD' in utf8) raw else utf8
        } else {
            raw
        }
        return if ('%' in text) decode(text, "UTF-8") ?: text else text
    }

    /** Null when the text is not what it claims to be. */
    private fun decode(text: String, charset: String): String? = try {
        // A plus sign stands for itself in a header.
        URLDecoder.decode(text.replace("+", "%2B"), Charset.forName(charset).name())
    } catch (_: IllegalArgumentException) {
        null
    }
}
