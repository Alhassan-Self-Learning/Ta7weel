package com.ta7weel.feature.intake.browser

import com.ta7weel.source.api.Link
import com.ta7weel.source.api.LinkClassifier
import com.ta7weel.source.api.LinkRoute
import com.ta7weel.source.api.OpenSources

/** What the browser may open. The same list decides as for links, so a site has one answer everywhere in the app. */
internal class PageRules(private val classifier: LinkClassifier, private val sources: OpenSources) {
    enum class Verdict {
        Allowed,

        /** A platform that Ta7weel never contacts. Its guide can be shown. */
        HandOff,

        /** In a private network, or an address that two programs could read differently. */
        Refused
    }

    fun judge(address: String): Verdict {
        // These hold their content themselves, and lead nowhere.
        if (INSIDE.any { address.startsWith(it, ignoreCase = true) }) return Verdict.Allowed
        val link = Link.parse(address) ?: return Verdict.Refused
        return when (classifier.classify(link)) {
            is LinkRoute.HandOff -> Verdict.HandOff
            LinkRoute.PrivateNetwork -> Verdict.Refused
            is LinkRoute.Open, LinkRoute.Direct -> Verdict.Allowed
        }
    }

    /** True for YouTube and the others with a way of their own. Nothing is taken from their pages. */
    fun hasOwnWay(link: Link): Boolean = (classifier.classify(link) as? LinkRoute.Open)?.platform?.guide != null

    /** Only by the name of the site. Elsewhere, an address that looks like a post is just a page. */
    fun post(link: Link): PageFind.Post? {
        if (classifier.classify(link) !is LinkRoute.Open) return null
        return (sources.find(link) as? OpenSources.Match.On)?.let { PageFind.Post(link, it.platform) }
    }

    private companion object {
        val INSIDE = listOf("data:", "blob:", "about:")
    }
}
