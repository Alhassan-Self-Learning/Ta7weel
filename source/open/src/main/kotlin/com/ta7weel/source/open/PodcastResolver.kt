package com.ta7weel.source.open

import com.ta7weel.core.model.FileFormat
import com.ta7weel.source.api.Link
import com.ta7weel.source.api.Resolution

/** Feeds with files in them, from any site. Recognised by their usual addresses, and then by what is in them. */
internal class PodcastResolver(private val web: OpenWeb) : OpenResolver("podcasts") {
    override fun matches(link: Link): Boolean {
        val path = link.path.trimEnd('/')
        if (FileFormat.fromName(path.substringAfterLast('/')) != null) return false
        return hosts.any(link.host::startsWith) || endings.any { path.endsWith(it, ignoreCase = true) } ||
            link.url?.queryParameter("feed") != null
    }

    override suspend fun ask(link: Link, allowHttp: Boolean): Resolution {
        val address = link.url ?: return Resolution.NotHere
        val accept = "application/rss+xml, application/atom+xml, application/xml;q=0.9, text/xml;q=0.9, */*;q=0.1"
        val feed = web.read(address, accept, allowHttp, FeedReader::read) ?: return Resolution.NotHere
        return Resolution.Items(feed.items.withoutSuggestions(), feed.about)
    }

    private companion object {
        val hosts = listOf("feeds.", "feed.", "rss.")
        val endings = listOf(".rss", ".xml", ".atom", "/feed", "/rss", "/podcast")
    }
}
