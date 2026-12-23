package com.ta7weel.source.open

import com.ta7weel.core.network.WebProblem
import com.ta7weel.source.api.PostProblem
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Asks a server which program it runs. Mastodon and PeerTube run on thousands of servers with names of their own,
 * and all of them answer this. See https://nodeinfo.diaspora.software.
 */
internal suspend fun OpenWeb.software(host: String): String? = try {
    val start = at(host).encodedPath("/.well-known/nodeinfo").build()
    val list = json(start)
    val description: HttpUrl? = list.objects("links")
        .filter { it.text("rel")?.startsWith("http://nodeinfo.diaspora.software/ns/schema/") == true }
        .firstNotNullOfOrNull { it.text("href")?.toHttpUrlOrNull() }
        // A server speaks for itself only.
        ?.takeIf { it.host == start.host && it.scheme == start.scheme }
    description?.let { json(it).optJSONObject("software")?.text("name")?.lowercase() }
} catch (e: Refusal) {
    if (e.problem == PostProblem.Busy) throw e
    null
} catch (e: WebProblem) {
    // Any other site answers with a page of its own, or not at all.
    if (e.canRetry) throw e
    null
}
