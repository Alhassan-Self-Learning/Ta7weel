package com.ta7weel.engine.media

import android.content.Context
import android.media.MediaFormat
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.inspector.MediaExtractorCompat
import com.ta7weel.engine.api.InputRef
import com.ta7weel.engine.api.VideoCodec
import java.io.IOException
import kotlin.math.roundToInt
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** What a file holds. Everything about time is in microseconds, as in Media3. */
internal data class Contents(
    val bytes: Long,
    /** Of the longest track. Null when the file does not say. */
    val durationUs: Long?,
    val picture: Picture?,
    val sound: Sound?,
    /** The file can be read from any point in time, and not only from its start. */
    val canSeek: Boolean
)

/** The first video track. [width] and [height] are how it is meant to be seen, after any turn. */
internal data class Picture(
    val mimeType: String,
    val width: Int,
    val height: Int,
    val framesPerSecond: Float?,
    val bitrate: Int?,
    /** Null for standard colours. */
    val curve: Curve?,
    val durationUs: Long?
) {
    val hdr: Boolean get() = curve != null

    val codec: VideoCodec? = when (mimeType) {
        MimeTypes.VIDEO_H264 -> VideoCodec.H264

        // Every phone reads this kind of Dolby Vision as HEVC.
        MimeTypes.VIDEO_H265, MimeTypes.VIDEO_DOLBY_VISION -> VideoCodec.Hevc

        MimeTypes.VIDEO_AV1 -> VideoCodec.Av1

        else -> null
    }
}

/** The first audio track. */
internal data class Sound(
    val mimeType: String,
    val channels: Int,
    val sampleRate: Int,
    val bitrate: Int?,
    val durationUs: Long?
)

/** Looks into files with the same code that Media3 converts them with, so that both agree about what is there. */
@OptIn(UnstableApi::class)
internal class MediaReader(private val context: Context) {
    /** Reads the start of the file, and its index. */
    fun look(uri: Uri): Contents = open(uri).use { extractor ->
        val formats = extractor.formats()
        val video = formats.firstOrNull { it.mimeType.startsWith("video/") }
        val audio = formats.firstOrNull { it.mimeType.startsWith("audio/") }
        val sound = audio?.let(::soundOf)
        val duration = listOfNotNull(video, audio).mapNotNull { it.long(MediaFormat.KEY_DURATION) }.maxOrNull()
        val bytes = sizeOf(uri)
        Contents(
            bytes = bytes,
            durationUs = duration,
            picture = video?.let { pictureOf(it, bytes, duration, sound) },
            sound = sound,
            canSeek = duration != null && extractor.canSeek(formats.indexOf(video ?: audio), duration)
        )
    }

    /** The first moment from [timeUs] on at which a video can start without being encoded again. */
    fun keyframeFrom(uri: Uri, timeUs: Long): Long? = open(uri).use { extractor ->
        val track = extractor.formats().indexOfFirst { it.mimeType.startsWith("video/") }
        if (track < 0) return null
        extractor.selectTrack(track)
        extractor.seekTo(timeUs, MediaExtractorCompat.SEEK_TO_NEXT_SYNC)
        extractor.sampleTime.takeIf { it >= timeUs - ROUNDING_US }
    }

    /**
     * How long the file really is, found by reading all of it. A sound file without an index only guesses, and a
     * recording that was streamed says nothing.
     */
    suspend fun measure(input: InputRef): Long = open(input.uri).use { extractor ->
        val context = currentCoroutineContext()
        val formats = extractor.formats()
        formats.indices.filter { formats[it].isPlayable }.forEach(extractor::selectTrack)
        var last = 0L
        var step = 0L
        var more = extractor.sampleTime >= 0
        while (more) {
            context.ensureActive()
            val time = extractor.sampleTime
            if (time > last) {
                step = time - last
                last = time
            }
            more = extractor.moveOn()
        }
        last + step
    }

    private fun open(uri: Uri): MediaExtractorCompat {
        val extractor = MediaExtractorCompat(context)
        try {
            extractor.setDataSource(context, uri, null)
            return extractor
        } catch (e: IOException) {
            extractor.release()
            throw e
        }
    }

    private fun MediaExtractorCompat.canSeek(track: Int, durationUs: Long): Boolean {
        selectTrack(track)
        seekTo(durationUs * 9 / 10, MediaExtractorCompat.SEEK_TO_PREVIOUS_SYNC)
        // A short video can have only one picture to start from, and is quick to read as a whole.
        return sampleTime > 0 || durationUs < SHORT_US
    }

    private fun pictureOf(format: MediaFormat, bytes: Long, durationUs: Long?, sound: Sound?): Picture {
        val sideways = (format.int(MediaFormat.KEY_ROTATION) ?: 0) % 180 != 0
        val across = format.int(PIXEL_WIDTH) ?: 1
        val down = format.int(PIXEL_HEIGHT) ?: 1
        val width = format.getInteger(MediaFormat.KEY_WIDTH) * across / down.coerceAtLeast(1)
        val height = format.getInteger(MediaFormat.KEY_HEIGHT)
        // What the sound does not need belongs to the picture. That is close, and most files do not say it.
        val whole = durationUs?.takeIf { it > 0 }?.let { bytes * 8 * US_PER_SECOND / it }
        val rest = whole?.minus(sound?.bitrate ?: 0)?.takeIf { it > 0 }
        return Picture(
            mimeType = format.mimeType,
            width = if (sideways) height else width,
            height = if (sideways) width else height,
            framesPerSecond = format.float(MediaFormat.KEY_FRAME_RATE)?.takeIf { it in 1f..1000f },
            // Some files name a goal here that they stayed far below.
            bitrate = listOfNotNull(format.int(MediaFormat.KEY_BIT_RATE)?.takeIf { it > 0 }, rest?.toInt()).minOrNull(),
            curve = when (format.int(MediaFormat.KEY_COLOR_TRANSFER)) {
                MediaFormat.COLOR_TRANSFER_ST2084 -> Curve.Pq
                MediaFormat.COLOR_TRANSFER_HLG -> Curve.Hlg
                else -> Curve.Hlg.takeIf { format.mimeType == MimeTypes.VIDEO_DOLBY_VISION }
            },
            durationUs = format.long(MediaFormat.KEY_DURATION)
        )
    }

    private fun soundOf(format: MediaFormat) = Sound(
        mimeType = format.mimeType,
        channels = format.int(MediaFormat.KEY_CHANNEL_COUNT)?.coerceAtLeast(1) ?: 2,
        sampleRate = format.int(MediaFormat.KEY_SAMPLE_RATE)?.takeIf { it > 0 } ?: 48_000,
        bitrate = format.int(MediaFormat.KEY_BIT_RATE)?.takeIf { it > 0 },
        durationUs = format.long(MediaFormat.KEY_DURATION)
    )

    private fun sizeOf(uri: Uri): Long =
        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }?.coerceAtLeast(0) ?: 0

    companion object {
        /** For pixels that are not square. Android names these keys from version 11 on, and Media3 fills them in on all. */
        private const val PIXEL_WIDTH = "sar-width"
        private const val PIXEL_HEIGHT = "sar-height"

        const val US_PER_SECOND = 1_000_000L

        /** Times are rounded to milliseconds on the way here. */
        private const val ROUNDING_US = 2_000L
        private const val SHORT_US = 10 * US_PER_SECOND
    }
}

internal val MediaFormat.mimeType: String get() = getString(MediaFormat.KEY_MIME).orEmpty()

internal val MediaFormat.isPlayable get() = mimeType.startsWith("video/") || mimeType.startsWith("audio/")

@OptIn(UnstableApi::class)
internal fun MediaExtractorCompat.formats(): List<MediaFormat> = (0 until trackCount).map(::getTrackFormat)

/**
 * Goes to the next sample, and returns false when there is none. At the end of a FLAC file, Media3 1.11 hands out the
 * last sample again and again, for ever. Two samples of FLAC never have the same time.
 */
@OptIn(UnstableApi::class)
internal fun MediaExtractorCompat.moveOn(): Boolean {
    val time = sampleTime
    val track = sampleTrackIndex
    if (!advance()) return false
    return sampleTime != time || sampleTrackIndex != track || getTrackFormat(track).mimeType != MimeTypes.AUDIO_FLAC
}

@OptIn(UnstableApi::class)
internal inline fun <T> MediaExtractorCompat.use(block: (MediaExtractorCompat) -> T): T = try {
    block(this)
} finally {
    release()
}

/** Extractors store some numbers as a whole number and others as a fraction, and it differs between formats. */
private fun MediaFormat.number(key: String): Number? = if (!containsKey(key)) {
    null
} else {
    try {
        getNumber(key)
    } catch (_: ClassCastException) {
        null
    }
}

internal fun MediaFormat.int(key: String): Int? = number(key)?.let { if (it is Float) it.roundToInt() else it.toInt() }

private fun MediaFormat.long(key: String): Long? = number(key)?.toLong()?.takeIf { it > 0 }

private fun MediaFormat.float(key: String): Float? = number(key)?.toFloat()
