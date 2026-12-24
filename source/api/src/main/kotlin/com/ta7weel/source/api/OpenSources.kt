package com.ta7weel.source.api

/**
 * All platforms that Ta7weel can ask about a post.
 *
 * To switch one off, write `off` as its route in `platforms.json`. Its links then get a message, and nothing is
 * sent to it.
 */
class OpenSources(private val classifier: () -> LinkClassifier, private val sources: List<OpenSource>) {
    sealed interface Match {
        val platform: Platform

        data class On(override val platform: Platform, val source: OpenSource) : Match

        data class Off(override val platform: Platform) : Match
    }

    /** Decides from the address alone. Null when it is no post, page or feed of any of them. */
    fun find(link: Link): Match? {
        val route = classifier().classify(link)
        if (route !is LinkRoute.Open && route != LinkRoute.Direct) return null
        // Also for an address that no source knows, because nothing at all goes to a platform that is off.
        if (route is LinkRoute.Open && !entry(route.platform.id).isOn) return Match.Off(route.platform)
        // The shape of an address is no proof. At a platform with an app of its own, only its own source may ask.
        val own = (route as? LinkRoute.Open)?.platform?.takeIf { it.guide != null }?.id
        val source = sources.firstOrNull { (own == null || it.id == own) && it.matches(link) } ?: return null
        val entry = entry(source.id)
        return if (entry.isOn) Match.On(entry.platform, source) else Match.Off(entry.platform)
    }

    private fun entry(id: String) = checkNotNull(classifier().openPlatform(id)) { "$id is not in the list" }
}
