package com.ta7weel.source.open

import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.network.WebAnswer
import com.ta7weel.core.network.WebClient
import com.ta7weel.core.network.WebProblem
import com.ta7weel.source.api.PostProblem
import java.io.IOException
import java.io.InputStream
import java.time.DateTimeException
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import org.json.JSONException
import org.json.JSONObject

/** The platform has answered, and the answer is no. */
internal class Refusal(val problem: PostProblem, val wait: Duration? = null) : Exception("$problem")

/**
 * Asks the documented interfaces of the platforms, without signing in.
 *
 * A server that wants fewer requests is left alone for as long as it says. Until then the answer comes from here.
 */
internal class OpenWeb(
    private val web: WebClient,
    /** Where a host is found. Only tests have another way. */
    private val origin: (host: String) -> String = { "https://$it" },
    private val now: () -> Long = System::currentTimeMillis
) {
    private val quietUntil = ConcurrentHashMap<String, Long>()

    /** The start of an address on [host]. */
    fun at(host: String): HttpUrl.Builder = origin(host).toHttpUrl().newBuilder()

    suspend fun json(address: HttpUrl): JSONObject = read(address, "application/json", allowHttp = !address.isHttps) {
        val bytes = it.readBytes()
        try {
            JSONObject(bytes.decodeToString())
        } catch (e: JSONException) {
            throw WebProblem(ErrorCode.ServerProblem, "Not the documented answer", cause = e)
        }
    }

    /** Throws a [Refusal] when the platform says no, and a [WebProblem] when there is no proper answer. */
    suspend fun <T> read(address: HttpUrl, accept: String, allowHttp: Boolean, parse: (InputStream) -> T): T {
        val host = address.host
        val wait = ((quietUntil[host] ?: 0) - now()).milliseconds
        if (wait.isPositive()) throw Refusal(PostProblem.Busy, wait)
        val request = Request.Builder().url(address).header("Accept", accept).build()
        return web.open(request, allowHttp) { response ->
            when (response.code) {
                429 -> {
                    val pause = pause(response)
                    quietUntil[host] = now() + pause.inWholeMilliseconds
                    throw Refusal(PostProblem.Busy, pause)
                }

                401, 403 -> throw Refusal(PostProblem.Private)

                408, 425 -> Unit

                in 400..499 -> throw Refusal(PostProblem.Gone)
            }
            WebAnswer.problem(response)?.let { throw it }
            try {
                parse(Limited(response.body.byteStream()))
            } catch (e: IOException) {
                throw WebClient.explain(e)
            }
        }
    }

    /** Mastodon writes a date, and Bluesky the seconds since 1970. */
    private fun pause(response: Response): Duration {
        val reset = response.header("X-RateLimit-Reset") ?: response.header("RateLimit-Reset")
        val time = reset?.trim()?.let { text ->
            text.toLongOrNull()?.times(1000) ?: try {
                Instant.parse(text).toEpochMilli()
            } catch (_: DateTimeException) {
                null
            }
        }
        val wait = WebAnswer.problem(response, now())?.retryAfter ?: time?.let { (it - now()).milliseconds }
        return (wait ?: usualPause).coerceIn(shortestPause, longestPause)
    }

    /** No answer about one post is longer than this. */
    private class Limited(private val source: InputStream) : InputStream() {
        private var left = MAX_BYTES

        override fun read(): Int = source.read().also { if (it >= 0) count(1) }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            source.read(buffer, offset, length).also { if (it > 0) count(it) }

        private fun count(bytes: Int) {
            left -= bytes
            if (left < 0) throw WebProblem(ErrorCode.ServerProblem, "The answer is too long")
        }
    }

    private companion object {
        const val MAX_BYTES = 16 * 1024 * 1024
        val usualPause = 1.minutes
        val shortestPause = 1_000.milliseconds
        val longestPause = 1.days
    }
}

/** Null when it is missing, `null` or empty. */
internal fun JSONObject.text(name: String): String? =
    if (isNull(name)) null else optString(name).trim().ifEmpty { null }

internal fun JSONObject.objects(name: String): List<JSONObject> =
    optJSONArray(name)?.let { list -> (0 until list.length()).mapNotNull(list::optJSONObject) }.orEmpty()

/** Some fields hold one text or a list of them. */
internal fun JSONObject.texts(name: String): List<String> = optJSONArray(name)
    ?.let { list -> (0 until list.length()).map(list::optString).filter(String::isNotBlank) }
    ?: listOfNotNull(text(name))
