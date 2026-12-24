package com.ta7weel.engine.api

import org.json.JSONException
import org.json.JSONObject

enum class Quality { High, Balanced, Small }

/** Turns a picture clockwise. */
enum class Turn(val degrees: Int) { None(0), Right(90), Half(180), Left(270) }

/** How the picture of a video is stored. H.264 plays everywhere, and the others need less space. */
enum class VideoCodec(val label: String) { H264("H.264"), Hevc("HEVC"), Av1("AV1") }

/** The part of a video or sound to keep. Null for [endMs] keeps everything after [startMs]. */
data class Trim(val startMs: Long, val endMs: Long? = null) {
    init {
        require(startMs >= 0 && (endMs == null || endMs > startMs)) { "From $startMs to $endMs" }
    }
}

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
    /** The shorter side of a video gets at most this many pixels, so 1080 means what everybody calls 1080p. */
    val shortestSide: Int? = null,
    /** Null keeps what the video has if possible, and is H.264 otherwise. */
    val videoCodec: VideoCodec? = null,
    /** Leaves the sound out of a video. */
    val mute: Boolean = false,
    val trim: Trim? = null,
    /** Off gives a video with HDR the standard colours that every screen shows correctly. */
    val keepHdr: Boolean = false,
    /** Of a GIF or a moving WebP. Null is a good one for most. */
    val framesPerSecond: Int? = null,
    /** Several pictures become one that moves. A GIF always does that, and a WebP only when it is asked for. */
    val moving: Boolean = false,
    /** How long each picture stays when several become one that moves. */
    val pictureMs: Int = USUAL_PICTURE_MS,
    /** Only for documents, and for pictures that become one. */
    val document: DocumentOptions = DocumentOptions()
) {
    init {
        require(longestSide == null || longestSide >= LEAST_SIDE) { "$longestSide pixels" }
        require(shortestSide == null || shortestSide >= LEAST_SIDE) { "$shortestSide pixels" }
        require(framesPerSecond == null || framesPerSecond in RATES) { "$framesPerSecond pictures a second" }
        require(pictureMs in PICTURE_MS) { "$pictureMs milliseconds" }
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
        .put(SHORTEST_SIDE, shortestSide)
        .put(VIDEO_CODEC, videoCodec?.name)
        .put(MUTE, mute)
        .put(TRIM_START, trim?.startMs)
        .put(TRIM_END, trim?.endMs)
        .put(KEEP_HDR, keepHdr)
        .put(FRAMES_PER_SECOND, framesPerSecond)
        .put(MOVING, moving)
        .put(PICTURE_MS_KEY, pictureMs)
        .put(DOCUMENT, document.takeIf { it != DocumentOptions() }?.toJson())
        .toString()

    companion object {
        const val LEAST_SIDE = 16
        const val LEAST_BYTES = 10_000L
        const val USUAL_PICTURE_MS = 500
        private val RATES = 1..60
        private val PICTURE_MS = 40..60_000

        private const val VERSION = "conversion"
        private const val QUALITY = "quality"
        private const val LONGEST_SIDE = "longest_side"
        private const val MAX_BYTES = "max_bytes"
        private const val TURN = "turn"
        private const val KEEP_LOCATION = "keep_location"
        private const val KEEP_DETAILS = "keep_details"
        private const val SHORTEST_SIDE = "shortest_side"
        private const val VIDEO_CODEC = "video_codec"
        private const val MUTE = "mute"
        private const val TRIM_START = "trim_start_ms"
        private const val TRIM_END = "trim_end_ms"
        private const val KEEP_HDR = "keep_hdr"
        private const val FRAMES_PER_SECOND = "frames_per_second"
        private const val MOVING = "moving"
        private const val PICTURE_MS_KEY = "picture_ms"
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
                    shortestSide = optInt(SHORTEST_SIDE).takeIf { it >= LEAST_SIDE },
                    videoCodec = VideoCodec.entries.find { it.name == optString(VIDEO_CODEC) },
                    mute = optBoolean(MUTE),
                    trim = trim(),
                    keepHdr = optBoolean(KEEP_HDR),
                    framesPerSecond = optInt(FRAMES_PER_SECOND).takeIf { it in RATES },
                    moving = optBoolean(MOVING),
                    pictureMs = optInt(PICTURE_MS_KEY).takeIf { it in PICTURE_MS } ?: USUAL_PICTURE_MS,
                    document = DocumentOptions.fromJson(optJSONObject(DOCUMENT))
                )
            }
        } catch (_: JSONException) {
            null
        } catch (_: IllegalArgumentException) {
            // A list of pages that makes no sense. Nobody can guess which pages were meant.
            null
        }

        private fun JSONObject.trim(): Trim? {
            if (!has(TRIM_START)) return null
            val start = optLong(TRIM_START).coerceAtLeast(0)
            return Trim(start, optLong(TRIM_END).takeIf { it > start })
        }
    }
}
