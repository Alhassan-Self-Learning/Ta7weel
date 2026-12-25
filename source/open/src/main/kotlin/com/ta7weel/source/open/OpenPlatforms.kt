package com.ta7weel.source.open

import com.ta7weel.core.network.WebClient
import com.ta7weel.source.api.Link
import com.ta7weel.source.api.LinkClassifier
import com.ta7weel.source.api.LinkRoute
import com.ta7weel.source.api.OpenSource
import com.ta7weel.source.api.OpenSources

/** Every platform with a documented interface. Create it once, because it remembers who asked for a break. */
object OpenPlatforms {
    /** [others] know their platform by its host, so they are asked first. */
    fun create(web: WebClient, classifier: () -> LinkClassifier, others: List<OpenSource> = emptyList()): OpenSources =
        OpenSources(classifier, others + resolvers(OpenWeb(web), classifier))

    /** An address can fit more than one. The first one is asked, so the vague ones come last. */
    internal fun resolvers(web: OpenWeb, classifier: () -> LinkClassifier): List<OpenSource> {
        val isListed: (String, Link) -> Boolean = { id, link ->
            (classifier().classify(link) as? LinkRoute.Open)?.platform?.id == id
        }
        return listOf(
            BlueskyResolver(web),
            CommonsResolver(web),
            ArchiveResolver(web),
            PeerTubeResolver(web, isListed),
            MastodonResolver(web, isListed),
            PodcastResolver(web)
        )
    }
}
