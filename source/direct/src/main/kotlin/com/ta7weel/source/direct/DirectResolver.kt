package com.ta7weel.source.direct

import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.UnsafeFiles
import com.ta7weel.core.network.WebAnswer
import com.ta7weel.core.network.WebClient
import com.ta7weel.core.network.WebProblem
import com.ta7weel.source.api.Link
import com.ta7weel.source.api.LinkClassifier
import com.ta7weel.source.api.LinkNames
import com.ta7weel.source.api.LinkRoute
import com.ta7weel.source.api.RemoteItem
import com.ta7weel.source.api.Resolution
import com.ta7weel.source.api.SourceResolver
import okhttp3.Request
import okhttp3.Response

/** A link that points at a file. Only the headers are read here, so it costs almost no data. */
class DirectResolver(private val web: WebClient, private val classifier: () -> LinkClassifier) : SourceResolver {
    override fun matches(link: Link) = classifier().classify(link) == LinkRoute.Direct

    override suspend fun resolve(link: Link, allowHttp: Boolean): Resolution = try {
        val item = askForHeaders(link, allowHttp) ?: askForOneByte(link, allowHttp)
        if (UnsafeFiles.isUnsafe(item.name, item.mimeType)) {
            Resolution.Unsupported(ErrorCode.UnsafeFile)
        } else {
            Resolution.Items(listOf(item))
        }
    } catch (e: WebProblem) {
        handOff(e) ?: throw e
    }

    private fun handOff(problem: WebProblem): Resolution? {
        val address = problem.address?.takeIf { problem.code == ErrorCode.RestrictedPlatform } ?: return null
        return when (val route = Link.parse(address)?.let(classifier()::classify)) {
            is LinkRoute.HandOff -> Resolution.NeedsHandOff(route.platform)
            is LinkRoute.Open -> Resolution.NeedsHandOff(route.platform)
            else -> null
        }
    }

    /** A short link can lead to a post. What answers there is a page about it, and never the file. */
    private fun requireNoPost(response: Response) {
        val address = response.request.url.toString()
        val route = Link.parse(address)?.let(classifier()::classify)
        if (route is LinkRoute.Open && route.platform.guide != null) {
            throw WebProblem(ErrorCode.RestrictedPlatform, "Leads to a post", address = address)
        }
    }

    /** Null when the server does not answer this kind of question. Many only answer real downloads. */
    private suspend fun askForHeaders(link: Link, allowHttp: Boolean): RemoteItem? = try {
        // Some servers send the file all the same. On a connection of its own it cannot get into the next answer.
        val request = Request.Builder().url(link.address).head().header("Connection", "close").build()
        web.open(request, allowHttp) { response ->
            requireNoPost(response)
            if (response.isSuccessful) {
                describe(
                    link,
                    response,
                    response.header("Content-Length")?.toLongOrNull()
                )
            } else {
                null
            }
        }
    } catch (e: WebProblem) {
        if (e.canRetry) null else throw e
    }

    private suspend fun askForOneByte(link: Link, allowHttp: Boolean): RemoteItem {
        val request = Request.Builder().url(link.address)
            .header("Range", "bytes=0-0")
            .header("Accept-Encoding", "identity")
            .build()
        return web.open(request, allowHttp) { response ->
            requireNoPost(response)
            // 416 is what an empty file gives.
            WebAnswer.problem(response)?.takeIf { response.code != RANGE_NOT_POSSIBLE }?.let { throw it }
            val size = when (response.code) {
                PART -> WebAnswer.contentRange(response)?.total
                RANGE_NOT_POSSIBLE -> null
                else -> response.header("Content-Length")?.toLongOrNull()
            }
            describe(link, response, size)
        }
    }

    private fun describe(link: Link, response: Response, size: Long?): RemoteItem {
        val type = response.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase()
        return RemoteItem(
            link = link,
            name = WebAnswer.fileName(response) ?: nameFrom(link, response),
            size = size?.takeIf { it >= 0 },
            mimeType = type
        )
    }

    /** The address the user shared is the one they know. The last one only counts when it looks more like a file. */
    private fun nameFrom(link: Link, response: Response): String? {
        val names = listOf(link.address, response.request.url.toString()).mapNotNull(LinkNames::fileName)
        return names.firstOrNull { FileFormat.fromName(it) != null || UnsafeFiles.isUnsafe(it, null) }
            ?: names.firstOrNull()
    }

    private companion object {
        const val PART = 206
        const val RANGE_NOT_POSSIBLE = 416
    }
}
