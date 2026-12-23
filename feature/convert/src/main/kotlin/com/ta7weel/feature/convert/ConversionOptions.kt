package com.ta7weel.feature.convert

import org.json.JSONException
import org.json.JSONObject

enum class Quality { High, Balanced, Small }

/** What the user chose, as it is stored with the job for the engine that will do it. */
data class ConversionOptions(val quality: Quality?) {
    fun toJson(): String = JSONObject().put(VERSION, 1).put(QUALITY, quality?.name).toString()

    companion object {
        private const val VERSION = "conversion"
        private const val QUALITY = "quality"

        /** Null when the text belongs to another kind of job. */
        fun fromJson(text: String): ConversionOptions? = try {
            JSONObject(text).takeIf { it.has(VERSION) }?.let { json ->
                ConversionOptions(Quality.entries.find { it.name == json.optString(QUALITY) })
            }
        } catch (_: JSONException) {
            null
        }
    }
}
