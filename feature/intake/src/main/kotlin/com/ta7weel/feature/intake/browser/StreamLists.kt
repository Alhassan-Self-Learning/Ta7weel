package com.ta7weel.feature.intake.browser

import com.ta7weel.core.network.WebClient
import com.ta7weel.core.network.WebProblem
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okio.Buffer

/**
 * Leaves out the streams that are only one quality of another one.
 *
 * A player first loads the list of all qualities and then the list of one or two of them. To the user that is one
 * video. Only the lists themselves say which ones belong together.
 */
internal class StreamLists(private val web: WebClient) {
    suspend fun withoutVersions(finds: List<PageFind>): List<PageFind> {
        // Nothing unencrypted is asked for, because the user has not been warned yet.
        val streams = finds.filterIsInstance<PageFind.Video>().filter { it.isStream && it.link.isSecure }
        if (streams.size < 2) return finds
        val named = coroutineScope {
            streams.take(MOST_LISTS).map { async { withTimeoutOrNull(PATIENCE) { namesIn(it) }.orEmpty() } }.awaitAll()
        }.flatten().toSet()
        return finds.filterNot { it is PageFind.Video && it.isStream && it.link.address.toHttpUrlOrNull() in named }
    }

    private suspend fun namesIn(stream: PageFind.Video): Set<HttpUrl> {
        val request = Request.Builder().url(stream.link.address)
            .apply { stream.referer?.let { header("Referer", it) } }
            .build()
        return try {
            web.open(request, allowHttp = false) { answer ->
                val text = Buffer()
                val source = answer.body.source()
                if (answer.isSuccessful) source.request(MOST_BYTES)
                text.write(source.buffer, minOf(source.buffer.size, MOST_BYTES))
                // The stream itself can stand in its own list. It is no version of itself.
                named(text.readUtf8(), answer.request.url) - setOfNotNull(stream.link.address.toHttpUrlOrNull())
            }
        } catch (_: WebProblem) {
            // Then the list is only longer than it could be.
            emptySet()
        }
    }

    companion object {
        private const val MOST_LISTS = 8
        private const val MOST_BYTES = 512L * 1024
        private val PATIENCE = 6.seconds
        private val attribute = Regex("URI=\"([^\"]+)\"")

        /** The other lists that an HLS list names. DASH has everything in one. */
        fun named(list: String, address: HttpUrl): Set<HttpUrl> {
            if (!list.trimStart('\uFEFF', ' ', '\r', '\n').startsWith("#EXTM3U")) return emptySet()
            return list.lineSequence().map(String::trim).flatMap { line ->
                when {
                    line.startsWith("#") -> attribute.findAll(line).map { it.groupValues[1] }
                    line.isEmpty() -> emptySequence()
                    else -> sequenceOf(line)
                }
            }.mapNotNull(address::resolve).toSet()
        }
    }
}
