package com.ta7weel.engine.api

import org.json.JSONException
import org.json.JSONObject

/** What the user agreed to for one link, as it is stored with the job for the engine that will load it. */
data class DownloadOptions(
    /** The user saw the warning, and accepts a connection without encryption for this link. */
    val allowHttp: Boolean = false
) {
    fun toJson(): String = JSONObject().put(VERSION, 1).put(ALLOW_HTTP, allowHttp).toString()

    companion object {
        private const val VERSION = "download"
        private const val ALLOW_HTTP = "allow_http"

        /** Null when the text belongs to another kind of job. */
        fun fromJson(text: String): DownloadOptions? = try {
            JSONObject(text).takeIf { it.has(VERSION) }?.let { DownloadOptions(it.optBoolean(ALLOW_HTTP)) }
        } catch (_: JSONException) {
            null
        }
    }
}
