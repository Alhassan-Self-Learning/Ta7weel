package com.ta7weel.engine.ffmpeg

import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.engine.api.VideoCodec
import kotlin.math.abs
import kotlin.math.roundToInt
import org.json.JSONException
import org.json.JSONObject

/** What FFprobe says about a file. */
internal data class Facts(
    val durationMs: Long?,
    val picture: Picture?,
    val sound: Sound?,
    /** The picture of an album, by its place among all streams. */
    val cover: Int? = null,
    /** Title, artist and so on, by the names that FFmpeg gives them. */
    val tags: Map<String, String> = emptyMap(),
    /** The file only gives a guess of its length, because it has no index. */
    val guessedLength: Boolean = false
) {
    /** The first video stream. [width] and [height] are how it is meant to be seen, after any turn. */
    data class Picture(
        val codec: String,
        val width: Int,
        val height: Int,
        val framesPerSecond: Double?,
        val bitrate: Int?,
        /** Each frame holds two half pictures of different moments, as on old television. */
        val interlaced: Boolean = false,
        val hdr: Boolean = false,
        /** Eight bits and the usual way to store colours, which is all that every phone plays. */
        val plain: Boolean = true,
        /** The pixels are as wide as they are high. */
        val square: Boolean = true
    ) {
        val phoneCodec: VideoCodec? = when (codec) {
            "h264" -> VideoCodec.H264
            "hevc" -> VideoCodec.Hevc
            else -> null
        }
    }

    data class Sound(
        val codec: String,
        val channels: Int,
        val sampleRate: Int,
        val bitrate: Int?,
        /** Of each sample, when nothing was lost before. Zero for MP3 and all the others that leave something out. */
        val bits: Int = 0
    )

    companion object {
        /** Everything that [read] looks for, and nothing about other streams that a file may have. */
        fun command(file: CommandFile): Command = Command.Builder(Tool.FFprobe)
            .add(
                "-show_entries",
                "format=format_name,duration,bit_rate:format_tags:stream_tags:stream_disposition=attached_pic:" +
                    "stream_side_data=rotation:stream=index,codec_type,codec_name,width,height,sample_aspect_ratio," +
                    "avg_frame_rate,r_frame_rate,duration,bit_rate,field_order,color_transfer,pix_fmt,channels," +
                    "sample_rate,bits_per_raw_sample,bits_per_sample",
                "-of",
                "json"
            )
            .read(file)
            .build()

        fun read(json: String): Facts = try {
            read(JSONObject(json))
        } catch (e: JSONException) {
            throw FileProblem(ErrorCode.DamagedFile, "FFprobe did not understand the file", e)
        }

        private fun read(all: JSONObject): Facts {
            val list = all.optJSONArray("streams")
            val streams = (0 until (list?.length() ?: 0)).mapNotNull { list?.optJSONObject(it) }
            val isCover = { stream: JSONObject -> stream.optJSONObject("disposition")?.optInt("attached_pic") == 1 }
            val video = streams.firstOrNull { it.optString("codec_type") == "video" && !isCover(it) && it.hasSize() }
            val audio = streams.firstOrNull { it.optString("codec_type") == "audio" }
            val cover = streams.firstOrNull { isCover(it) && it.optString("codec_name") in coverCodecs }
            val format = all.optJSONObject("format") ?: JSONObject()
            val duration = format.seconds("duration")
                ?: listOfNotNull(video, audio).mapNotNull { it.seconds("duration") }.maxOrNull()
            val sound = audio?.let(::soundOf)
            return Facts(
                durationMs = duration?.let { (it * 1000).toLong() }?.takeIf { it > 0 },
                picture = video?.let { pictureOf(it, format, sound) },
                sound = sound,
                cover = cover?.optInt("index"),
                tags = tagsOf(format, audio),
                guessedLength = duration == null || format.optString("format_name") in guessing
            )
        }

        private fun JSONObject.hasSize() = optInt("width") > 0 && optInt("height") > 0

        private fun pictureOf(stream: JSONObject, format: JSONObject, sound: Sound?): Picture {
            val shape = stream.optString("sample_aspect_ratio").split(':').mapNotNull { it.toDoubleOrNull() }
            val ratio = shape.takeIf { it.size == 2 && it.all { side -> side > 0 } }?.let { it[0] / it[1] } ?: 1.0
            var width = stream.getInt("width")
            var height = stream.getInt("height")
            // Making one side longer keeps every pixel that is there.
            if (ratio > 1) width = (width * ratio).roundToInt() else height = (height / ratio).roundToInt()
            val sideData = stream.optJSONArray("side_data_list")
            val turned = (0 until (sideData?.length() ?: 0)).any { index ->
                abs(sideData?.optJSONObject(index)?.optInt("rotation") ?: 0) % 180 == 90
            }
            // Some files only know the bitrate of everything together.
            val bitrate = stream.number("bit_rate")
                ?: format.number("bit_rate")?.let { it - (sound?.bitrate ?: 0) }?.takeIf { it > 0 }
            return Picture(
                codec = stream.optString("codec_name", UNKNOWN),
                width = if (turned) height else width,
                height = if (turned) width else height,
                framesPerSecond = stream.rate("avg_frame_rate") ?: stream.rate("r_frame_rate"),
                bitrate = bitrate,
                interlaced = stream.optString("field_order") in setOf("tt", "bb", "tb", "bt"),
                hdr = stream.optString("color_transfer") in setOf("smpte2084", "arib-std-b67"),
                plain = stream.optString("pix_fmt") in setOf("yuv420p", "yuvj420p"),
                square = ratio == 1.0
            )
        }

        private fun soundOf(stream: JSONObject): Sound {
            val codec = stream.optString("codec_name", UNKNOWN)
            val whole = codec in lossless || codec.startsWith("pcm_")
            return Sound(
                codec = codec,
                channels = stream.optInt("channels").coerceAtLeast(1),
                sampleRate = stream.number("sample_rate") ?: 44_100,
                bitrate = stream.number("bit_rate"),
                bits = if (whole) stream.number("bits_per_raw_sample") ?: stream.number("bits_per_sample") ?: 16 else 0
            )
        }

        /** Ogg keeps them with the sound, and all the others with the file. Only the ones listed here are known at all. */
        private fun tagsOf(format: JSONObject, audio: JSONObject?): Map<String, String> {
            val found = mutableMapOf<String, String>()
            for (tags in listOfNotNull(audio?.optJSONObject("tags"), format.optJSONObject("tags"))) {
                for (key in tags.keys()) {
                    val name = key.lowercase()
                    if (name in kept) tags.optString(key).trim().takeIf { it.isNotEmpty() }?.let { found[name] = it }
                }
            }
            return found
        }

        private fun JSONObject.seconds(key: String) = optString(key).toDoubleOrNull()?.takeIf { it > 0 }
        private fun JSONObject.number(key: String) = optString(key).toIntOrNull()?.takeIf { it > 0 }

        private fun JSONObject.rate(key: String): Double? {
            val parts = optString(key).split('/').mapNotNull { it.toDoubleOrNull() }
            // Some old files claim a thousand pictures a second, which is only how they count time.
            return parts.takeIf { it.size == 2 && it[1] > 0 }?.let { it[0] / it[1] }?.takeIf { it in 1.0..240.0 }
        }

        private const val UNKNOWN = "unknown"
        private val coverCodecs = setOf("mjpeg", "png")
        private val guessing = setOf("mp3", "aac", "ac3", "eac3", "amr", "mpeg", "mpegvideo", "mpegts", "flv")
        private val lossless = setOf("flac", "alac", "wmalossless")

        /** Not the comment or the name of the program, which can say more than somebody wants to share. */
        private val kept = setOf(
            "title", "artist", "album", "album_artist", "composer", "genre", "date", "track", "disc",
            RECORDED_AT, PLACE
        )
        const val RECORDED_AT = "creation_time"
        const val PLACE = "location"
    }
}
