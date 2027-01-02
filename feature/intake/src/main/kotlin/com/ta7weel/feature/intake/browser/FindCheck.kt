package com.ta7weel.feature.intake.browser

import com.ta7weel.core.files.FormatDetector
import com.ta7weel.core.model.MediaKind
import com.ta7weel.core.network.WebAnswer
import com.ta7weel.core.network.WebClient
import com.ta7weel.core.network.WebProblem
import com.ta7weel.source.api.LinkNames
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.Response

/** What is left of the finds of a page. */
internal data class Offer(
    val finds: List<PageFind>,
    /** The site refused something, or did not answer. */
    val isIncomplete: Boolean = false
)

/**
 * Asks for the beginning of everything that looks like a video, the same way as the download does later.
 *
 * A page can only say where its video is, and not what is there. Without this, a web page or a refusal would become a
 * task that cannot work, and the user would hear of it much later. The lists of streams also say which of them are only
 * one quality of another one. To the user that is one video.
 */
internal class FindCheck(
    /** Sends a request and gives the answer to the function. Tests answer themselves. */
    private val send: suspend (Request, (Response) -> Result) -> Result
) {
    constructor(web: WebClient) : this({ request, use -> web.open(request, allowHttp = false) { use(it) } })

    sealed interface Result {
        /** With the addresses that the list of a stream names. */
        data class Usable(val find: PageFind, val names: Set<HttpUrl> = emptySet()) : Result

        data object NoVideo : Result

        data object Refused : Result
    }

    suspend fun check(finds: List<PageFind>): Offer {
        // Nothing unencrypted is asked for, because the user has not been warned yet.
        val asked = finds.filter { it is PageFind.Video && it.link.isSecure }.take(MOST_QUESTIONS).toSet()
        val results = coroutineScope {
            finds.map { find ->
                async { if (find is PageFind.Video && find in asked) ask(find) else Result.Usable(find) }
            }.awaitAll()
        }
        val usable = results.filterIsInstance<Result.Usable>()
        val versions = usable.flatMap { it.names }.toSet()
        return Offer(
            usable.map { it.find }.filterNot {
                it is PageFind.Video && it.isStream && it.link.address.toHttpUrlOrNull() in versions
            },
            isIncomplete = Result.Refused in results
        )
    }

    private suspend fun ask(video: PageFind.Video): Result {
        val request = Request.Builder().url(video.link.address)
            .header("Accept-Encoding", "identity")
            .apply {
                video.referer?.let { header("Referer", it) }
                if (!video.isStream) header("Range", "bytes=0-${HEAD_BYTES - 1}")
            }
            .build()
        return try {
            withTimeoutOrNull(PATIENCE) { send(request) { look(video, it) } } ?: Result.Refused
        } catch (_: WebProblem) {
            Result.Refused
        }
    }

    private fun look(video: PageFind.Video, answer: Response): Result {
        WebAnswer.problem(answer)?.let { throw it }
        val head = answer.start(HEAD_BYTES)
        val start = head.decodeToString()
        if (StreamLists.isHls(start)) {
            // The stream itself can stand in its own list. It is no version of itself.
            val own = setOfNotNull(video.link.address.toHttpUrlOrNull())
            val names = StreamLists.named(answer.start(LIST_BYTES).decodeToString(), answer.request.url) - own
            return Result.Usable(video.copy(isStream = true), names)
        }
        if (StreamLists.isDash(start)) return Result.Usable(video.copy(isStream = true))
        val type = answer.header("Content-Type")?.substringBefore(';')?.trim()
        val format = FormatDetector.detect(LinkNames.of(video.link), type) { head.inputStream() }
        return if (format?.kind == MediaKind.Video) Result.Usable(video) else Result.NoVideo
    }

    /** Looks ahead, so that it can be asked for more afterwards. */
    private fun Response.start(limit: Long): ByteArray {
        val ahead = body.source().peek()
        ahead.request(limit)
        return ahead.readByteArray(minOf(limit, ahead.buffer.size))
    }

    private companion object {
        val PATIENCE = 8.seconds
        const val MOST_QUESTIONS = 12
        const val HEAD_BYTES = 8L * 1024
        const val LIST_BYTES = 512L * 1024
    }
}
