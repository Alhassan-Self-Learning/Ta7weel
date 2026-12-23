package com.ta7weel.engine.media

import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.Estimate
import com.ta7weel.engine.api.Quality
import com.ta7weel.engine.api.VideoCodec
import com.ta7weel.engine.media.MediaReader.Companion.US_PER_SECOND
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** What happens to the picture of a video. */
internal sealed interface PicturePlan {
    data object Copy : PicturePlan

    data class Encode(
        val codec: VideoCodec,
        val width: Int,
        val height: Int,
        val bitrate: Int,
        /** False for a video with HDR gives it the standard colours. */
        val keepHdr: Boolean = false
    ) : PicturePlan
}

internal sealed interface SoundPlan {
    data object Copy : SoundPlan

    data class Encode(val bitrate: Int) : SoundPlan

    /** Every sample as it is, for WAV. */
    data object Samples : SoundPlan
}

/** Everything that is decided before the work starts. The estimate in the sheet comes from the same plan. */
internal data class MediaPlan(
    /** Null leaves the picture out. */
    val picture: PicturePlan?,
    val sound: SoundPlan?,
    val startUs: Long,
    /** Null goes on to the end. */
    val endUs: Long?,
    /** Null when only doing it will tell. */
    val durationUs: Long?,
    val bytes: Long?
) {
    val estimate: Estimate?
        get() = bytes?.let {
            Estimate(it, losesQuality = picture is PicturePlan.Encode || sound is SoundPlan.Encode)
        }
}

/**
 * Decides what is copied and what is encoded again, for one file. Copying takes seconds and loses nothing, so
 * something is only encoded when the choice of the user cannot be reached without.
 */
@OptIn(UnstableApi::class)
internal class MediaPlanner(
    private val source: Contents,
    private val target: FileFormat,
    private val options: ConversionOptions
) {
    private val picture = source.picture?.takeIf { target == FileFormat.Mp4 }
    private val sound = source.sound?.takeIf { target != FileFormat.Mp4 || !options.mute }
    private val startUs = (options.trim?.startMs ?: 0) * 1000

    private val lengthUs: Long? =
        listOfNotNull(picture?.durationUs, sound?.durationUs).maxOrNull() ?: source.durationUs
    private val endUs: Long? = options.trim?.endMs?.times(1000)?.takeIf { lengthUs == null || it < lengthUs }
    private val durationUs: Long? = (endUs ?: lengthUs)?.minus(startUs)

    init {
        if (picture == null && sound == null) {
            throw FileProblem(ErrorCode.NoSound, "Nothing is left of the file")
        }
        if (durationUs != null && durationUs <= 0) {
            throw FileProblem(ErrorCode.DamagedFile, "The part to keep starts after the end")
        }
    }

    /** The picture could be copied, if only the part to keep starts where a video can start. */
    val needsKeyframe: Boolean get() = startUs > 0 && picture != null && canCopy(picture)

    /** [keyframeUs] is the first possible start of a video from the chosen start on. */
    fun plan(keyframeUs: Long? = null): MediaPlan {
        // Starting a moment later is worth not encoding a whole video. Starting earlier would show what was cut.
        val snapped = keyframeUs?.takeIf { needsKeyframe && it - startUs <= SNAP_US }
        val copy = picture != null && canCopy(picture) && (startUs == 0L || snapped != null)
        val start = if (copy) max(startUs, snapped ?: 0) else startUs
        val length = durationUs?.minus(start - startUs)
        return build(copy, start, length).let { plan ->
            val limit = options.maxBytes ?: return plan
            if ((plan.bytes ?: 0) <= limit && plan.picture !is PicturePlan.Encode) plan else within(limit)
        }
    }

    /** Encodes everything so that it needs at most [limit] bytes. */
    fun within(limit: Long): MediaPlan {
        val seconds = (durationUs ?: throw FileProblem(ErrorCode.DamagedFile, "No length to divide the size by"))
            .toDouble() / US_PER_SECOND
        val total = limit * 8 * ROOM / seconds
        val soundBitrate = sound?.let {
            min(encodedSound(it), (total * SOUND_SHARE).toInt()).coerceAtLeast(it.leastBitrate)
        }
        val pictureBitrate = picture?.let { (total - (soundBitrate ?: 0)).toInt() }
        val encoded = picture?.let { encode(it, sizeOf(it)) }?.let { wanted ->
            val bitrate = min(wanted.bitrate, checkNotNull(pictureBitrate))
            smallEnough(wanted, bitrate, picture.rate())
        }
        val rates = (encoded?.bitrate ?: 0) + (soundBitrate ?: 0)
        return MediaPlan(
            picture = encoded,
            sound = soundBitrate?.let(SoundPlan::Encode),
            startUs = startUs,
            endUs = endUs,
            durationUs = durationUs,
            bytes = (rates * seconds / 8).toLong()
        )
    }

    private fun build(copyPicture: Boolean, start: Long, length: Long?): MediaPlan {
        val picturePlan = picture?.let { if (copyPicture) PicturePlan.Copy else encode(it, sizeOf(it)) }
        val soundPlan = sound?.let(::planFor)
        val seconds = length?.let { it.toDouble() / US_PER_SECOND }
        val rates = listOfNotNull(
            picture?.let {
                if (picturePlan is PicturePlan.Encode) picturePlan.bitrate else it.bitrate ?: return@let null
            },
            sound?.let {
                when (soundPlan) {
                    is SoundPlan.Encode -> soundPlan.bitrate
                    SoundPlan.Samples -> it.sampleRate * it.channels * 16
                    else -> it.bitrate ?: encodedSound(it)
                }
            }
        )
        val known = picture == null || picturePlan is PicturePlan.Encode || picture.bitrate != null
        return MediaPlan(
            picture = picturePlan,
            sound = soundPlan,
            startUs = start,
            endUs = endUs,
            durationUs = length,
            bytes = seconds?.takeIf { known }?.let { (rates.sumOf(Int::toLong) * it / 8 * WRAPPING).toLong() }
        )
    }

    private fun canCopy(picture: Picture): Boolean {
        val codec = picture.codec ?: return false
        val wanted = options.videoCodec ?: codec
        val bitrate = picture.bitrate
        return codec == wanted && codec in copied + setOfNotNull(options.videoCodec) &&
            (!picture.hdr || options.keepHdr) &&
            sizeOf(picture) == picture.width to picture.height &&
            (
                options.quality == Quality.High ||
                    (bitrate != null && bitrate <= bitrateFor(picture, codec, picture.width, picture.height))
                )
    }

    private fun encode(picture: Picture, size: Pair<Int, Int>): PicturePlan.Encode {
        val keepHdr = picture.hdr && options.keepHdr
        val codec = options.videoCodec?.takeIf { !keepHdr || it != VideoCodec.H264 }
            // H.264 has no HDR that phones can write.
            ?: if (keepHdr) VideoCodec.Hevc else VideoCodec.H264
        val (width, height) = size.first.even() to size.second.even()
        return PicturePlan.Encode(codec, width, height, bitrateFor(picture, codec, width, height), keepHdr)
    }

    /** Never larger than it is. */
    private fun sizeOf(picture: Picture): Pair<Int, Int> {
        val short = min(picture.width, picture.height)
        val long = max(picture.width, picture.height)
        val scale = minOf(
            1.0,
            options.shortestSide?.let { it.toDouble() / short } ?: 1.0,
            options.longestSide?.let { it.toDouble() / long } ?: 1.0
        )
        if (scale == 1.0) return picture.width to picture.height
        return (picture.width * scale).roundToInt().even() to (picture.height * scale).roundToInt().even()
    }

    /** Never more than the source has, seen in the light of what each format needs for the same picture. */
    private fun bitrateFor(picture: Picture, codec: VideoCodec, width: Int, height: Int): Int {
        val pixels = width.toDouble() * height
        val goal = pixels * picture.rate() * bitsPerPixel.getValue(options.quality) * codec.effort
        val sameAsSource = picture.bitrate?.let { bitrate ->
            val smaller = (pixels / (picture.width.toDouble() * picture.height)).coerceAtMost(1.0).pow(0.75)
            bitrate * smaller * codec.effort / picture.effort * GENERATION
        }
        return min(goal, sameAsSource ?: goal).coerceIn(LEAST_PICTURE.toDouble(), MOST_PICTURE.toDouble()).toInt()
    }

    private fun Picture.rate(): Double {
        val rate = (framesPerSecond ?: 30f).toDouble()
        // Twice the pictures do not need twice the space, because they differ less.
        return if (rate <= 30) max(rate, 10.0) else 30 * (rate / 30).pow(0.6)
    }

    private val Picture.effort get() = codec?.effort ?: if (mimeType == MimeTypes.VIDEO_VP9) 0.65 else 1.0

    private fun smallEnough(wanted: PicturePlan.Encode, bitrate: Int, rate: Double): PicturePlan.Encode {
        val least = LEAST_BITS_PER_PIXEL * wanted.codec.effort * rate
        val scale = min(1.0, sqrt(max(bitrate, 0) / (least * wanted.width * wanted.height)))
        val width = (wanted.width * scale).roundToInt().even()
        val height = (wanted.height * scale).roundToInt().even()
        if (min(width, height) < min(LEAST_SIDE, min(wanted.width, wanted.height))) {
            throw FileProblem(ErrorCode.TooLarge, "$bitrate bits a second are too few for this video")
        }
        return wanted.copy(width = width, height = height, bitrate = bitrate)
    }

    private fun planFor(sound: Sound): SoundPlan = when {
        target == FileFormat.Wav -> SoundPlan.Samples
        sound.mimeType != MimeTypes.AUDIO_AAC -> SoundPlan.Encode(encodedSound(sound))
        options.quality == Quality.High || (sound.bitrate ?: 0) <= soundGoal(sound) * 5 / 4 -> SoundPlan.Copy
        else -> SoundPlan.Encode(encodedSound(sound))
    }

    private fun encodedSound(sound: Sound): Int = min(
        soundGoal(sound),
        sound.bitrate?.times(3)?.div(2) ?: Int.MAX_VALUE
    ).coerceIn(sound.leastBitrate, sound.mostBitrate)

    /** AAC holds at most six bits for each sample, and half of that is already more than anybody hears. */
    private val Sound.mostBitrate get() = sampleRate * min(channels, 2) * 3

    private val Sound.leastBitrate get() = min(LEAST_SOUND, mostBitrate)

    private fun soundGoal(sound: Sound): Int {
        val stereo = when (options.quality) {
            Quality.High -> 192_000
            Quality.Balanced -> 128_000
            Quality.Small -> 80_000
        }
        return if (sound.channels == 1) stereo * 5 / 8 else stereo
    }

    companion object {
        /** AV1 is copied only when it was asked for, because many phones cannot play it. */
        private val copied = setOf(VideoCodec.H264, VideoCodec.Hevc)

        /** For H.264. A 1080p video with 30 pictures a second gets 8, 4.5 or 2.5 million bits a second. */
        private val bitsPerPixel = mapOf(Quality.High to 0.13, Quality.Balanced to 0.072, Quality.Small to 0.04)
        private const val LEAST_BITS_PER_PIXEL = 0.035

        /** Encoding again needs a little more to look the same. */
        private const val GENERATION = 1.15
        private const val LEAST_PICTURE = 100_000
        private const val MOST_PICTURE = 60_000_000
        private const val LEAST_SOUND = 48_000
        private const val LEAST_SIDE = 144

        /** What the container adds. */
        private const val WRAPPING = 1.01

        /** Encoders do not hit the number exactly. */
        private const val ROOM = 0.92
        private const val SOUND_SHARE = 0.2
        const val SNAP_US = 250_000L

        /** How many bits a format needs, compared with H.264. */
        private val VideoCodec.effort
            get() = when (this) {
                VideoCodec.H264 -> 1.0
                VideoCodec.Hevc -> 0.65
                VideoCodec.Av1 -> 0.55
            }

        /** Encoders take only even numbers. */
        private fun Int.even() = (this / 2 * 2).coerceAtLeast(2)
    }
}

internal val VideoCodec.mimeType: String
    get() = when (this) {
        VideoCodec.H264 -> MimeTypes.VIDEO_H264
        VideoCodec.Hevc -> MimeTypes.VIDEO_H265
        VideoCodec.Av1 -> MimeTypes.VIDEO_AV1
    }
