package com.ta7weel.source.api

import android.content.Context
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject

/** A site that Ta7weel knows by name. */
data class Platform(
    val id: String,
    private val englishName: String,
    private val arabicName: String,
    /** The way over the official app. Null where Ta7weel never needs it. */
    val guide: HandOffGuide? = null
) {
    /** [language] is a code such as `ar`. */
    fun name(language: String): String = if (language == ARABIC) arabicName else englishName
}

/** How to save something with the platform's own app and bring it to Ta7weel. */
data class HandOffGuide(
    private val englishSteps: List<String>,
    private val arabicSteps: List<String>,
    private val englishNote: String,
    private val arabicNote: String,
    /** The official apps, by the names Android knows them by. The first one that is installed is opened. */
    val apps: List<String>,
    /** When the steps were last compared with what the platform says, or with its app. */
    val checkedOn: LocalDate,
    /** The version of the official app that the steps were followed in. Null until someone has done that. */
    val testedVersion: String?
) {
    fun steps(language: String): List<String> = if (language == ARABIC) arabicSteps else englishSteps

    /** What the platform does not let anyone save. */
    fun note(language: String): String = if (language == ARABIC) arabicNote else englishNote
}

private const val ARABIC = "ar"

/** What may be done with a link. Decided on the phone, before anything is contacted. */
sealed interface LinkRoute {
    /** The site does not allow downloads. No request may ever go to it. */
    data class HandOff(val platform: Platform) : LinkRoute

    /** Ta7weel can ask the site what is in a post. Not every address there is one. */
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
class LinkClassifier internal constructor(
    private val routes: Map<String, LinkRoute>,
    private val open: Map<String, OpenPlatform>
) {
    /** A platform with a documented interface. [isOn] is false when `platforms.json` says `off`. */
    data class OpenPlatform(val platform: Platform, val isOn: Boolean)

    /** Null when the list does not have this [id]. */
    fun openPlatform(id: String): OpenPlatform? = open[id]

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
        private const val OFF = "off"
        private const val HOME = ".home.arpa"
        private val localEndings = setOf(Link.LOCALHOST, "local", "lan", "internal", "home", "corp", "intranet")

        /** Reads the list from the app itself. Takes some milliseconds, so not on the main thread. */
        fun load(context: Context): LinkClassifier =
            parse(context.assets.open(FILE).use { it.readBytes().decodeToString() })

        /** The same from the text of the list, for tests that change something in it. */
        fun parse(json: String): LinkClassifier {
            val routes = mutableMapOf<String, LinkRoute>()
            val open = mutableMapOf<String, OpenPlatform>()
            JSONObject(json).getJSONArray("platforms").objects().forEach { entry ->
                val route = route(entry)
                if (route is LinkRoute.Open) {
                    open[route.platform.id] = OpenPlatform(route.platform, isOn = entry.getString("route") != OFF)
                }
                entry.getJSONArray("hosts").strings().forEach { host ->
                    require(routes.put(host, route) == null) { "$host is in the list twice" }
                }
            }
            return LinkClassifier(routes, open)
        }

        private fun route(entry: JSONObject): LinkRoute {
            val names = entry.getJSONObject("name")
            val platform = Platform(
                id = entry.getString("id"),
                englishName = names.getString("en"),
                arabicName = names.getString("ar"),
                guide = if (entry.has("guide")) guide(entry) else null
            )
            return when (val route = entry.getString("route")) {
                "handoff" -> {
                    requireNotNull(platform.guide) { "${platform.id} needs a guide" }
                    LinkRoute.HandOff(platform)
                }

                "open", OFF -> LinkRoute.Open(platform)

                "direct" -> LinkRoute.Direct

                else -> throw IllegalArgumentException("Unknown route $route")
            }
        }

        private fun guide(platform: JSONObject): HandOffGuide {
            val entry = platform.getJSONObject("guide")
            val steps = entry.getJSONObject("steps")
            val note = entry.getJSONObject("note")
            return HandOffGuide(
                englishSteps = steps.getJSONArray("en").strings(),
                arabicSteps = steps.getJSONArray("ar").strings(),
                englishNote = note.getString("en"),
                arabicNote = note.getString("ar"),
                apps = entry.getJSONArray("apps").strings(),
                checkedOn = LocalDate.parse(entry.getString("checkedOn")),
                testedVersion = if (entry.isNull("testedVersion")) null else entry.getString("testedVersion")
            )
        }

        private fun JSONArray.objects() = (0 until length()).map(::getJSONObject)

        private fun JSONArray.strings() = (0 until length()).map(::getString)
    }
}
