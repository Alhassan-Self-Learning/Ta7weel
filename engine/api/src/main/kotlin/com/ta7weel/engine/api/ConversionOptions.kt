package com.ta7weel.engine.api

import org.json.JSONException
import org.json.JSONObject

enum class Quality { High, Balanced, Small }

/** Turns a picture clockwise. */
enum class Turn(val degrees: Int) { None(0), Right(90), Half(180), Left(270) }

/** What the user chose, as it is stored with the job for the engine that will do it. */
data class ConversionOptions(
    val quality: Quality = Quality.High,
    /** The longer side of a picture gets at most this many pixels. Null keeps its size. Nothing is made larger. */
    val longestSide: Int? = null,
    /** The file gets at most this large, whatever [quality] says. */
    val maxBytes: Long? = null,
    val turn: Turn = Turn.None,
    /** Off removes the place a photo was taken. */
    val keepLocation: Boolean = false,
    /** Off removes when and with which camera a photo was taken. */
    val keepDetails: Boolean = false,
    /** Only for documents, and for pictures that become one. */
    val document: DocumentOptions = DocumentOptions()
) {
    init {
        require(longestSide == null || longestSide >= LEAST_SIDE) { "$longestSide pixels" }
        require(maxBytes == null || maxBytes >= LEAST_BYTES) { "$maxBytes bytes" }
    }

    fun toJson(): String = JSONObject()
        .put(VERSION, 1)
        .put(QUALITY, quality.name)
        .put(LONGEST_SIDE, longestSide)
        .put(MAX_BYTES, maxBytes)
        .put(TURN, turn.degrees)
        .put(KEEP_LOCATION, keepLocation)
        .put(KEEP_DETAILS, keepDetails)
        .put(DOCUMENT, document.takeIf { it != DocumentOptions() }?.toJson())
        .toString()

    companion object {
        const val LEAST_SIDE = 16
        const val LEAST_BYTES = 10_000L

        private const val VERSION = "conversion"
        private const val QUALITY = "quality"
        private const val LONGEST_SIDE = "longest_side"
        private const val MAX_BYTES = "max_bytes"
        private const val TURN = "turn"
        private const val KEEP_LOCATION = "keep_location"
        private const val KEEP_DETAILS = "keep_details"
        private const val DOCUMENT = "document"

        /**
         * Null when the text belongs to another kind of job. A value that is missing or makes no sense becomes its
         * default, which keeps less about the user and not more.
         */
        fun fromJson(text: String): ConversionOptions? = try {
            JSONObject(text).takeIf { it.has(VERSION) }?.run {
                ConversionOptions(
                    quality = Quality.entries.find { it.name == optString(QUALITY) } ?: Quality.High,
                    longestSide = optInt(LONGEST_SIDE).takeIf { it >= LEAST_SIDE },
                    maxBytes = optLong(MAX_BYTES).takeIf { it >= LEAST_BYTES },
                    turn = Turn.entries.find { it.degrees == optInt(TURN) } ?: Turn.None,
                    keepLocation = optBoolean(KEEP_LOCATION),
                    keepDetails = optBoolean(KEEP_DETAILS),
                    document = DocumentOptions.fromJson(optJSONObject(DOCUMENT))
                )
            }
        } catch (_: JSONException) {
            null
        } catch (_: IllegalArgumentException) {
            // A list of pages that makes no sense. Nobody can guess which pages were meant.
            null
        }
    }
}
