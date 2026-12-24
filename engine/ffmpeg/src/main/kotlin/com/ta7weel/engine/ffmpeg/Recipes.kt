package com.ta7weel.engine.ffmpeg

import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.MediaKind
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.Estimate
import com.ta7weel.engine.api.Kept
import com.ta7weel.engine.api.Quality
import com.ta7weel.engine.api.Trim
import com.ta7weel.engine.api.Turn
import com.ta7weel.engine.api.VideoCodec
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** How many pixels and bits a new video gets. */
internal data class VideoPlan(val width: Int, val height: Int, val bitrate: Int, val soundBitrate: Int?)

/**
 * Writes the commands for one file. All decisions are made here, from what is known about the file and what the user
 * chose, so they can be tested without FFmpeg.
 */
internal class Recipes(
    private val source: CommandFile,
    private val facts: Facts,
    private val target: FileFormat,
    private val options: ConversionOptions
) {
    private val picture = facts.picture
    private val sound = facts.sound

    /** Of the result. Null when only doing it will tell. */
    val durationMs: Long? = run {
        val trim = options.trim
        val end = listOfNotNull(facts.durationMs, trim?.endMs).minOrNull()
        end?.minus(trim?.startMs ?: 0)
    }

    init {
        if (target.isSound && sound == null) throw FileProblem(ErrorCode.NoSound, "There is no sound in the file")
        if (!target.isSound && picture == null) {
            throw FileProblem(ErrorCode.UnsupportedFormat, "There is no picture in the file")
        }
        if (durationMs != null && durationMs <= 0) {
            throw FileProblem(ErrorCode.DamagedFile, "The part to keep starts after the end")
        }
    }

    /** What the result says about itself. Everything else that the file knew is left behind. */
    val tags: Map<String, String> = facts.tags.filterKeys { name ->
        when (name) {
            Facts.RECORDED_AT -> target == FileFormat.Mp4 && options.keepDetails

            Facts.PLACE -> target == FileFormat.Mp4 && options.keepLocation

            // The title of a song belongs to it. The one of a video can be anything.
            else -> kept(target) != Kept.Nothing && picture == null
        }
    }

    // Sound

    /** [tags] is a file that [tagFile] wrote. */
    fun sound(tags: File?, output: File): Command = start().apply {
        val sound = checkNotNull(sound)
        if (tags != null) read(CommandFile.Own(tags), "-f", "ffmetadata")
        add("-map", "0:a:0")
        if (facts.cover != null && target in keepsCover) {
            add("-map", "0:${facts.cover}", "-c:v", "copy", "-disposition:v:0", "attached_pic")
            add("-metadata:s:v", "title=Album cover", "-metadata:s:v", "comment=Cover (front)")
        }
        addTags(tags)
        if (copiesSound) add("-c:a", "copy") else addEncoder(sound)
        when (target) {
            // Version 2.3 is the one that every player reads.
            FileFormat.Mp3 -> add("-id3v2_version", "3").write(output, "mp3")

            FileFormat.Opus -> write(output, "opus")

            FileFormat.Ogg -> write(output, "ogg")

            FileFormat.Flac -> write(output, "flac")

            FileFormat.M4a -> write(output, "ipod")

            FileFormat.Wav -> write(output, "wav")

            else -> throw FileProblem(ErrorCode.UnsupportedFormat, "$target is no sound")
        }
    }.build()

    private val copiesSound = target == FileFormat.M4a && sound?.codec == "aac" && options.quality == Quality.High

    private fun Command.Builder.addEncoder(sound: Facts.Sound) {
        val choice = options.quality.ordinal
        // Only for headphones and speakers. More than two channels would make most players refuse the file.
        if (sound.channels > 2 && target !in keepsChannels) add("-ac", "2")
        when (target) {
            // Every part of the sound gets what it needs, so a voice becomes much smaller than music.
            FileFormat.Mp3 -> add("-c:a", "libmp3lame", "-q:a", listOf("0", "3", "6")[choice])

            FileFormat.Opus -> add("-c:a", "libopus", "-b:a", "${opusRate(sound)}")

            FileFormat.Ogg -> add("-c:a", "libvorbis", "-q:a", listOf("6", "4", "1")[choice])

            FileFormat.Flac -> if (sound.bits > 16) {
                add("-c:a", "flac", "-sample_fmt", "s32", "-bits_per_raw_sample", "24")
            } else {
                add("-c:a", "flac", "-sample_fmt", "s16")
            }

            FileFormat.Wav -> add("-c:a", "pcm_s16le")

            else -> add("-c:a", "aac", "-b:a", "${aacRate(sound)}")
        }
    }

    private fun opusRate(sound: Facts.Sound): Int {
        val stereo = listOf(160_000, 112_000, 64_000)[options.quality.ordinal]
        return if (sound.channels == 1) stereo * 5 / 8 else stereo
    }

    private fun aacRate(sound: Facts.Sound): Int {
        val stereo = listOf(192_000, 128_000, 80_000)[options.quality.ordinal]
        val goal = if (sound.channels == 1) stereo * 5 / 8 else stereo
        // AAC holds at most six bits for each sample, and half of that is already more than anybody hears.
        return min(goal, sound.sampleRate * min(sound.channels, 2) * 3)
    }

    // Video

    /** The picture can stay as it is when it is one that phones play and nothing about it has to change. */
    val copiesPicture: Boolean = picture != null && target == FileFormat.Mp4 && picture.phoneCodec != null &&
        (options.videoCodec ?: picture.phoneCodec) == picture.phoneCodec &&
        picture.plain && picture.square && !picture.interlaced && !picture.hdr &&
        options.trim == null && options.turn == Turn.None && options.quality == Quality.High &&
        options.maxBytes == null && sizeOf(picture) == picture.width to picture.height

    private val hasSound = sound != null && !options.mute

    fun copy(tags: File?, output: File): Command = start().apply {
        if (tags != null) read(CommandFile.Own(tags), "-f", "ffmetadata")
        add("-map", "0:v:0", "-c:v", "copy")
        // iPhones only play HEVC under this name.
        if (picture?.phoneCodec == VideoCodec.Hevc) add("-tag:v", "hvc1")
        addSoundOfVideo(sound?.let(::aacRate))
        addTags(tags)
        write(output, "mp4")
    }.build()

    /** [encoder] is the name of one, or null for the best one of the phone. */
    fun video(plan: VideoPlan, encoder: String?, tags: File?, output: File): Command = start().apply {
        if (tags != null) read(CommandFile.Own(tags), "-f", "ffmetadata")
        add("-map", "0:v:0", "-vf", (shape(plan.width, plan.height) + "format=nv12").joinToString(","))
        // The other way asks the encoder in turns with a time limit, and slow ones then gave a video without pictures.
        add("-c:v", "h264_mediacodec", "-ndk_codec", "1", "-ndk_async", "1")
        add("-b:v", "${plan.bitrate}", "-g", "${(rate() * 2).roundToInt()}")
        if (encoder != null) add("-codec_name", encoder)
        add("-fps_mode", "vfr")
        addSoundOfVideo(plan.soundBitrate)
        addTags(tags)
        write(output, "mp4")
    }.build()

    private fun Command.Builder.addSoundOfVideo(bitrate: Int?) {
        if (!hasSound || sound == null || bitrate == null) return
        add("-map", "0:a:0")
        if (sound.codec == "aac" && options.trim == null && bitrate >= aacRate(sound)) {
            add("-c:a", "copy")
        } else {
            add("-c:a", "aac", "-b:a", "$bitrate")
            if (sound.channels > 2) add("-ac", "2")
        }
    }

    /** [limit] is in bytes, for the whole file. */
    fun planVideo(limit: Long? = options.maxBytes): VideoPlan {
        val picture = checkNotNull(picture)
        val (width, height) = sizeOf(picture).let { it.first.even() to it.second.even() }
        val soundGoal = sound?.takeIf { hasSound }?.let(::aacRate)
        val goal = bitrateFor(picture, width, height)
        if (limit == null) return VideoPlan(width, height, goal, soundGoal)
        val seconds = (durationMs ?: throw FileProblem(ErrorCode.DamagedFile, "No length to divide the size by")) / 1e3
        val total = limit * 8 * ROOM / seconds
        val forSound = soundGoal?.let { min(it, (total * SOUND_SHARE).toInt()).coerceAtLeast(min(it, LEAST_SOUND)) }
        val bitrate = min(goal, (total - (forSound ?: 0)).toInt())
        val scale = min(1.0, sqrt(max(bitrate, 0) / (LEAST_BITS_PER_PIXEL * steadyRate() * width * height)))
        val smaller = (width * scale).roundToInt().even() to (height * scale).roundToInt().even()
        if (min(smaller.first, smaller.second) < min(LEAST_SIDE, min(width, height))) {
            throw FileProblem(ErrorCode.TooLarge, "$bitrate bits a second are too few for this video")
        }
        return VideoPlan(smaller.first, smaller.second, bitrate, forSound)
    }

    private fun bitrateFor(picture: Facts.Picture, width: Int, height: Int): Int {
        val pixels = width.toDouble() * height
        val goal = pixels * steadyRate() * listOf(0.13, 0.072, 0.04)[options.quality.ordinal]
        // Old formats need more bits than H.264, so as many as before are always enough.
        val before = picture.bitrate?.let {
            it * GENERATION * (pixels / (picture.width.toDouble() * picture.height)).coerceAtMost(1.0).pow(0.75)
        }
        return min(goal, before ?: goal).coerceIn(LEAST_PICTURE, MOST_PICTURE).toInt()
    }

    private fun rate() = picture?.framesPerSecond ?: 30.0

    /** Twice the pictures do not need twice the space, because they differ less. */
    private fun steadyRate() = rate().let { if (it <= 30) max(it, 10.0) else 30 * (it / 30).pow(0.6) }

    /** Never larger than it is. */
    private fun sizeOf(picture: Facts.Picture): Pair<Int, Int> {
        val scale = minOf(
            1.0,
            options.shortestSide?.let { it.toDouble() / min(picture.width, picture.height) } ?: 1.0,
            options.longestSide?.let { it.toDouble() / max(picture.width, picture.height) } ?: 1.0
        )
        if (scale == 1.0) return picture.width to picture.height
        return (picture.width * scale).roundToInt().coerceAtLeast(1) to
            (picture.height * scale).roundToInt().coerceAtLeast(1)
    }

    // Moving pictures

    /** The first of two steps: finds the colours that suit this video best. A GIF has only 256 of them. */
    fun palette(output: File): Command = start().apply {
        val colors = listOf(256, 160, 80)[options.quality.ordinal]
        val filters = movingShape() + "palettegen=max_colors=$colors:stats_mode=diff"
        add("-map", "0:v:0", "-vf", filters.joinToString(","), "-frames:v", "1", "-c:v", "png")
        write(output, "image2pipe")
    }.build()

    fun gif(palette: File, output: File): Command = start().apply {
        read(CommandFile.Own(palette), "-f", "png_pipe")
        val dither = if (options.quality == Quality.Small) "bayer:bayer_scale=4" else "sierra2_4a"
        val filters = movingShape().joinToString(",")
        add("-filter_complex", "[0:v:0]$filters[x];[x][1:v:0]paletteuse=dither=$dither:diff_mode=rectangle")
        addTags(null)
        add("-loop", "0")
        write(output, "gif")
    }.build()

    /** [steps] is the file of [Command.Builder.tell]. */
    fun webP(steps: File, output: File): Command = start().apply {
        add("-map", "0:v:0", "-vf", movingShape().joinToString(","))
        add("-c:v", "libwebp_anim", "-quality", webPQuality(options.quality), "-loop", "0")
        addTags(null)
        tell(steps)
        write(output, "webp")
    }.build()

    /** What the moving picture will look like. */
    val movingSize: Pair<Int, Int>
        get() = sizeOf(checkNotNull(picture)).let { (width, height) ->
            val scale = min(1.0, (options.longestSide ?: USUAL_MOVING_SIDE) / max(width, height).toDouble())
            (width * scale).roundToInt().coerceAtLeast(1) to (height * scale).roundToInt().coerceAtLeast(1)
        }

    private fun movingShape(): List<String> {
        val (width, height) = movingSize
        val wanted = options.framesPerSecond ?: USUAL_MOVING_RATE
        // More pictures than the video has would only make the file larger.
        val rate = picture?.framesPerSecond?.takeIf { it < wanted } ?: wanted
        return listOf("fps=$rate") + shape(width, height)
    }

    // Everything

    private fun start() = Command.Builder(Tool.FFmpeg).apply {
        add("-hide_banner", "-nostdin", "-y")
        read(source, *trim(options.trim))
    }

    /** In front of the input, FFmpeg goes straight to the place and does not decode what comes before. */
    private fun trim(trim: Trim?): Array<String> = buildList {
        if (trim == null) return@buildList
        if (trim.startMs > 0) addAll(listOf("-ss", "${trim.startMs}ms"))
        trim.endMs?.let { addAll(listOf("-t", "${it - trim.startMs}ms")) }
    }.toTypedArray()

    /** Drops everything the file says about itself, and takes only what is in [tags]. */
    private fun Command.Builder.addTags(tags: File?) {
        add("-map_metadata", if (tags != null) "1" else "-1", "-map_chapters", "-1")
        // Ogg keeps the titles with the sound, and would take all of them over.
        if (target.isSound) add("-map_metadata:s:a:0", if (tags != null) "1:g" else "-1")
    }

    /** FFmpeg turns a video on its own if the camera was held another way. [width] and [height] come after that. */
    private fun shape(width: Int, height: Int): List<String> = buildList {
        val picture = checkNotNull(picture)
        if (picture.interlaced) add("bwdif=mode=send_frame:deint=interlaced")
        val colors = when {
            // Keeps the brightness of ordinary things and lets the brightest ones go white.
            picture.hdr -> ":out_primaries=bt709:out_transfer=bt709:out_color_matrix=bt709"

            else -> ""
        }
        add("scale=$width:$height:flags=lanczos$colors")
        add("setsar=1")
        when (options.turn) {
            Turn.None -> Unit
            Turn.Right -> add("transpose=clock")
            Turn.Half -> addAll(listOf("hflip", "vflip"))
            Turn.Left -> add("transpose=cclock")
        }
    }

    /** Null when nobody can say. A GIF depends too much on what is in the video. */
    fun estimate(): Estimate? {
        val seconds = (durationMs ?: return null) / 1e3
        fun bytes(rate: Int) = (rate * seconds / 8).toLong()
        val sound = sound
        return when {
            target == FileFormat.Mp4 && copiesPicture -> {
                val rate = picture?.bitrate ?: return null
                Estimate(bytes(rate + (sound?.takeIf { hasSound }?.let(::aacRate) ?: 0)), losesQuality = false)
            }

            target == FileFormat.Mp4 -> planVideo().run {
                Estimate(bytes(bitrate + (soundBitrate ?: 0)), losesQuality = true)
            }

            sound == null -> null

            target == FileFormat.Wav ->
                Estimate(bytes(sound.sampleRate * sound.channels * 16), losesQuality = false)

            target == FileFormat.M4a -> Estimate(bytes(aacRate(sound)), losesQuality = !copiesSound)

            target == FileFormat.Opus -> Estimate(bytes(opusRate(sound)), losesQuality = true)

            target == FileFormat.Mp3 || target == FileFormat.Ogg -> {
                val stereo = listOf(230_000, 165_000, 110_000)[options.quality.ordinal]
                val ogg = if (target == FileFormat.Ogg) 0.85 else 1.0
                val rate = (if (sound.channels == 1) stereo * 5 / 8 else stereo) * ogg
                Estimate(bytes(rate.toInt()), losesQuality = true)
            }

            else -> null
        }
    }

    companion object {
        const val USUAL_MOVING_SIDE = 480
        const val USUAL_MOVING_RATE = 15

        fun kept(target: FileFormat): Kept = when (target) {
            in keepsCover -> Kept.TitleAndCover
            FileFormat.Opus, FileFormat.Ogg -> Kept.Title
            else -> Kept.Nothing
        }

        private val keepsCover = setOf(FileFormat.Mp3, FileFormat.Flac, FileFormat.M4a)
        private val keepsChannels = setOf(FileFormat.Flac, FileFormat.Wav)
        private const val LEAST_BITS_PER_PIXEL = 0.035
        private const val GENERATION = 1.15
        private const val LEAST_PICTURE = 100_000.0
        private const val MOST_PICTURE = 60_000_000.0
        private const val LEAST_SOUND = 48_000
        private const val LEAST_SIDE = 144

        /** Encoders do not hit the number exactly. */
        private const val ROOM = 0.92
        private const val SOUND_SHARE = 0.2

        private val FileFormat.isSound get() = kind == MediaKind.Audio

        /** Encoders take only even numbers. */
        private fun Int.even() = (this / 2 * 2).coerceAtLeast(2)

        /**
         * The titles as a small file that FFmpeg reads. As part of a command they would be words of a stranger in it,
         * and Android would break signs such as an emoji on the way.
         */
        fun tagFile(tags: Map<String, String>): String = buildString {
            append(";FFMETADATA1\n")
            tags.forEach { (name, value) ->
                val safe = value.replace(Regex("[=;#\\\\\n]")) { "\\${it.value}" }.replace("\u0000", "")
                append(name).append('=').append(safe).append('\n')
            }
        }

        /** The first of two steps for pictures that become one that moves. [frames] holds them as PNG, one after another. */
        fun paletteOf(frames: File, output: File): Command = overFrames(frames, USUAL_RATE)
            .add("-map", "0:v:0", "-vf", "palettegen", "-frames:v", "1", "-c:v", "png")
            .write(output, "image2pipe")
            .build()

        fun gifOf(frames: File, palette: File, options: ConversionOptions, output: File): Command =
            overFrames(frames, options.rate)
                .read(CommandFile.Own(palette), "-f", "png_pipe")
                .add("-filter_complex", "[0:v:0][1:v:0]paletteuse=dither=sierra2_4a", "-loop", "0")
                .write(output, "gif")
                .build()

        fun webPOf(frames: File, options: ConversionOptions, output: File): Command = overFrames(frames, options.rate)
            .add("-map", "0:v:0", "-c:v", "libwebp_anim", "-quality", webPQuality(options.quality), "-loop", "0")
            .write(output, "webp")
            .build()

        private fun overFrames(frames: File, rate: String) = Command.Builder(Tool.FFmpeg)
            .add("-hide_banner", "-nostdin", "-y")
            .read(CommandFile.Own(frames), "-f", "png_pipe", "-framerate", rate)

        private val ConversionOptions.rate get() = "1000/$pictureMs"
        private const val USUAL_RATE = "25"

        private fun webPQuality(quality: Quality) = listOf("85", "70", "45")[quality.ordinal]

        /** The first picture of a TIFF, turned the right way up. Damage is an error, and not half a picture. */
        fun tiff(source: CommandFile, output: File): Command = Command.Builder(Tool.FFmpeg)
            .add("-hide_banner", "-nostdin", "-y", "-xerror")
            .read(source, "-err_detect", "explode", "-f", "tiff_pipe")
            .add("-frames:v", "1", "-map_metadata", "-1", "-c:v", "png")
            .write(output, "image2pipe")
            .build()
    }
}
