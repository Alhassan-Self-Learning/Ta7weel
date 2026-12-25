package com.ta7weel.source.social

import com.ta7weel.source.api.Link
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** The platforms, by the names they have in `platforms.json`, and what the addresses of their posts look like. */
enum class SocialPlatform(
    val id: String,
    private val isPost: (host: String, path: String, url: HttpUrl) -> Boolean,
    /** It has songs and nothing else. People want those as MP3, whatever the site keeps. */
    val isMusic: Boolean = false
) {
    YouTube(
        "youtube",
        { host, path, url ->
            when {
                host == "youtu.be" -> Regex("/$VIDEO/?").matches(path)
                !isAt(host, "youtube.com") -> false
                path.trimEnd('/') == "/watch" -> url.queryParameter("v")?.let(Regex(VIDEO)::matches) == true
                else -> Regex("/(shorts|live|embed|v)/$VIDEO/?|/clip/[\\w-]+/?").matches(path)
            }
        }
    ),
    TikTok(
        "tiktok",
        { host, path, _ ->
            when (host) {
                "vm.tiktok.com", "vt.tiktok.com" -> Regex("/\\w+/?").matches(path)
                else -> isAt(host, "tiktok.com") && Regex("/@[\\w.-]*/video/\\d+/?|/t/\\w+/?").matches(path)
            }
        }
    ),
    Instagram(
        "instagram",
        { host, path, _ ->
            isAt(host, "instagram.com") &&
                Regex("(/[\\w.]+)?/(p|tv|reels?)/[\\w-]{5,}/?|/share/((p|reel)/)?[\\w-]{5,}/?").matches(path)
        }
    ),
    X(
        "x",
        { host, path, _ ->
            when {
                host == "t.co" -> Regex("/\\w+/?").matches(path)

                !isAt(host, "x.com") && !isAt(host, "twitter.com") -> false

                else -> Regex(
                    "/(i/web|\\w+)/status(es)?/\\d+(/(video|photo)/\\d+)?/?|/i/broadcasts/\\w+/?"
                ).matches(path)
            }
        }
    ),

    /** `fetch.py` looks at the end of a short link in the same way. */
    SoundCloud(
        "soundcloud",
        { host, path, _ ->
            when (host) {
                "on.soundcloud.com" -> Regex("/\\w+/?").matches(path)

                "soundcloud.com", "www.soundcloud.com", "m.soundcloud.com" ->
                    Regex("/(?!($OWN_PAGES)/)[\\w-]+/(?!($LISTS)/?$)[\\w-]+/?").matches(path)

                else -> false
            }
        },
        isMusic = true
    )
    ;

    /** Decides from the address alone. A channel, a list and a page of settings are no posts. */
    fun matches(link: Link): Boolean {
        val url = link.address.toHttpUrlOrNull() ?: return false
        return isPost(url.host, url.encodedPath, url)
    }

    companion object {
        private const val VIDEO = "[\\w-]{11}"

        /** The first word of an address of SoundCloud is a person, or one of these. */
        private const val OWN_PAGES = "discover|stations|you|search|charts|pages|settings|upload|tags|people|" +
            "terms-of-use"

        /** And the second one is a song, or one of these. */
        private const val LISTS = "tracks|popular-tracks|toptracks|albums|sets|reposts|likes|spotlight|comments|" +
            "followers|following|recommended"

        private fun isAt(host: String, site: String) = host == site || host.endsWith(".$site")

        fun of(link: Link): SocialPlatform? = entries.find { it.matches(link) }
    }
}
