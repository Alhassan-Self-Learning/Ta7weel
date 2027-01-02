package com.ta7weel.engine.api

import org.json.JSONException
import org.json.JSONObject

/** What the user agreed to for one link, as it is stored with the job for the engine that will load it. */
data class DownloadOptions(
    /** The user saw the warning, and accepts a connection without encryption for this link. */
    val allowHttp: Boolean = false,
    /** Null for a link that was handed over as it is. */
    val picked: PickedFile? = null,
    /** The site that showed the file, as `https://example.org/`. Set for a file from the browser, and sent along. */
    val referer: String? = null,
    /** The shorter side of the picture that a stream should have at most. Null takes the best one up to 1080p. */
    val side: Int? = null
) {
    fun toJson(): String = JSONObject()
        .put(VERSION, 1)
        .put(ALLOW_HTTP, allowHttp)
        // A null value leaves the name out.
        .put(
            PICKED,
            picked?.let {
                JSONObject().put(AUTHOR, it.author).put(LICENCE, it.licence).put(CHOICE, it.choice)
            }
        )
        .put(REFERER, referer)
        .put(SIDE, side)
        .toString()

    companion object {
        private const val VERSION = "download"
        private const val ALLOW_HTTP = "allow_http"
        private const val PICKED = "picked"
        private const val REFERER = "referer"
        private const val SIDE = "side"
        private const val AUTHOR = "author"
        private const val LICENCE = "licence"
        private const val CHOICE = "choice"

        /** Null when the text belongs to another kind of job. */
        fun fromJson(text: String): DownloadOptions? = try {
            JSONObject(text).takeIf { it.has(VERSION) }?.let { options ->
                DownloadOptions(
                    options.optBoolean(ALLOW_HTTP),
                    options.optJSONObject(PICKED)?.let(::pickedFile),
                    options.text(REFERER),
                    options.optInt(SIDE).takeIf { it > 0 }
                )
            }
        } catch (_: JSONException) {
            null
        }

        private fun pickedFile(entry: JSONObject) =
            PickedFile(entry.text(AUTHOR), entry.text(LICENCE), entry.text(CHOICE))

        private fun JSONObject.text(name: String): String? = if (has(name)) getString(name) else null
    }
}

/**
 * A file the user picked from a post. Its address and name are known, so nobody has to ask for them again.
 * The rest is kept with the file, because licences ask for the name of the author.
 */
data class PickedFile(
    val author: String? = null,
    val licence: String? = null,
    /** Set when the link of the job leads to a post. Says what to load from it, in the words of its source. */
    val choice: String? = null
)
