package com.ta7weel.source.api

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** A site that Ta7weel knows by name. */
data class Platform(val id: String, private val englishName: String, private val arabicName: String) {
    /** [language] is a code such as `ar`. */
    fun name(language: String): String = if (language == "ar") arabicName else englishName
}

/** What may be done with a link. Decided on the phone, before anything is contacted. */
sealed interface LinkRoute {
    /** The site does not allow downloads. No request may ever go to it. */
    data class HandOff(val platform: Platform) : LinkRoute

    /** The site publishes its media through a documented interface. */
    data class Open(val platform: Platform) : LinkRoute

    /** Not a known site, or one that serves plain files. The server has to say whether this is one. */
    data object Direct : LinkRoute

    /** An address in the user's own network, or in the phone itself. No request may go to it. */
    data object PrivateNetwork : LinkRoute
}

/**
 * Chooses the route of a link from its host alone, with a list that is part of the app.
 *
 * Every link has to pass here first, and so does every address a server redirects to.
 */
class LinkClassifier internal constructor(private val routes: Map<String, LinkRoute>) {
    fun classify(link: Link): LinkRoute = when {
        isPrivate(link.host) -> LinkRoute.PrivateNetwork
        else -> namesAbove(link.host).firstNotNullOfOrNull(routes::get) ?: LinkRoute.Direct
    }

    /** `m.youtube.com`, then `youtube.com`, then `com`. So `notyoutube.com` never matches. */
    private fun namesAbove(host: String): Sequence<String> =
        generateSequence(host) { name -> name.substringAfter('.', "").ifEmpty { null } }

    private fun isPrivate(host: String) =
        IpAddress.parse(host)?.isPrivate ?: (host.substringAfterLast('.') in localEndings || host.endsWith(HOME))

    companion object {
        private const val FILE = "platforms.json"
        private const val HOME = ".home.arpa"
        private val localEndings = setOf(Link.LOCALHOST, "local", "lan", "internal", "home", "corp", "intranet")

        /** Reads the list from the app itself. Takes some milliseconds, so not on the main thread. */
        fun load(context: Context): LinkClassifier =
            parse(context.assets.open(FILE).use { it.readBytes().decodeToString() })

        internal fun parse(json: String): LinkClassifier {
            val platforms = JSONObject(json).getJSONArray("platforms").objects()
            return LinkClassifier(
                buildMap {
                    platforms.forEach { entry ->
                        val route = route(entry)
                        entry.getJSONArray("hosts").strings().forEach { host ->
                            require(put(host, route) == null) { "$host is in the list twice" }
                        }
                    }
                }
            )
        }

        private fun route(entry: JSONObject): LinkRoute {
            val names = entry.getJSONObject("name")
            val platform = Platform(entry.getString("id"), names.getString("en"), names.getString("ar"))
            return when (val route = entry.getString("route")) {
                "handoff" -> LinkRoute.HandOff(platform)
                "open" -> LinkRoute.Open(platform)
                "direct" -> LinkRoute.Direct
                else -> throw IllegalArgumentException("Unknown route $route")
            }
        }

        private fun JSONArray.objects() = (0 until length()).map(::getJSONObject)

        private fun JSONArray.strings() = (0 until length()).map(::getString)
    }
}
