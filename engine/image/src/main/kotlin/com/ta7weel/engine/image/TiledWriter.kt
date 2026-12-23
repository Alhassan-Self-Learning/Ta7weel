package com.ta7weel.engine.image

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecInfo.CodecCapabilities
import android.media.MediaCodecInfo.EncoderCapabilities
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.util.Log
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.files.isStorageFull
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.engine.api.Quality
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/**
 * Writes HEIC and AVIF with the video encoder of the phone, one square tile after the other.
 *
 * Both formats are single frames of a video codec in a file of their own. AndroidX has a writer for them too, but it
 * keeps three more copies of the picture in memory, or loads all of it into the graphics chip, which has a limit of
 * its own. Here only one tile is open besides the picture. The settings for the encoder are nearly the same.
 */
internal class TiledWriter private constructor(
    private val codecType: String,
    private val imageType: String,
    /** The encoder works in blocks of this many pixels. */
    private val block: Int,
    /** The first version of Android that puts this codec into a picture file. */
    private val since: Int
) : PictureWriter {
    override val variesByPhone = true
    override val isPossible get() = Build.VERSION.SDK_INT >= since && encoders().isNotEmpty()
    override val longestSide = 65_000
    override val bytesPerPixel = 0.0
    override val keepsAlpha = false
    override val keepsColors = false
    override val qualities = 30..95

    override fun percentFor(quality: Quality) = when (quality) {
        Quality.High -> 88
        Quality.Balanced -> 72
        Quality.Small -> 50
    }

    /** The best first. One with a constant quality fits pictures better than one with a constant amount of data. */
    private fun encoders(): List<MediaCodecInfo> = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
        .filter { it.isEncoder && !it.isAlias && codecType in it.supportedTypes }
        .filter { info ->
            val can = info.getCapabilitiesForType(codecType)
            can.videoCapabilities?.isSizeSupported(TILE, TILE) == true &&
                CodecCapabilities.COLOR_FormatYUV420Flexible in can.colorFormats
        }
        .sortedWith(
            compareByDescending<MediaCodecInfo> { it.getCapabilitiesForType(codecType).hasConstantQuality }
                .thenByDescending { it.isHardwareAccelerated }
        )

    override fun write(picture: Bitmap, quality: Int, details: PictureDetails, file: File, ensureActive: () -> Unit) {
        val block = details.toBlock(checkNotNull(file.parentFile))
        var problem: Exception? = null

        /** The words come from the codec or the muxer, which know nothing about the user's file. */
        fun remember(encoder: MediaCodecInfo, e: Exception) {
            val more = (e as? MediaCodec.CodecException)?.diagnosticInfo.orEmpty()
            Log.w("Ta7weelImages", "${encoder.name}, ${picture.width} x ${picture.height}: $e $more")
            problem = e
        }
        for (encoder in encoders()) {
            // Also turns a cancelled encoder's error into what it is.
            ensureActive()
            file.delete()
            try {
                return Writing(encoder, picture, quality, file, ensureActive).run(block)
            } catch (e: IllegalStateException) {
                ensureActive()
                remember(encoder, e)
            } catch (e: IllegalArgumentException) {
                remember(encoder, e)
            } catch (e: IOException) {
                if (e.isStorageFull()) throw e
                remember(encoder, e)
            }
        }
        throw FileProblem(ErrorCode.UnsupportedFormat, "No encoder of this phone wrote $imageType", problem)
    }

    private inner class Writing(
        private val encoder: MediaCodecInfo,
        private val picture: Bitmap,
        private val quality: Int,
        private val file: File,
        private val ensureActive: () -> Unit
    ) {
        private val can = encoder.getCapabilitiesForType(codecType)
        private val video = checkNotNull(can.videoCapabilities)
        private val modes = checkNotNull(can.encoderCapabilities)
        private val grid = gridFor(picture.width, picture.height, block, video::isSizeSupported)
        private val pixels = TilePixels(grid.tileWidth, grid.tileHeight)
        private val info = MediaCodec.BufferInfo()
        private var sent = 0
        private var received = 0
        private var endSent = false
        private var movedAt = System.nanoTime()

        fun run(details: ByteArray?) {
            val codec = MediaCodec.createByCodecName(encoder.name)
            try {
                codec.configure(codecFormat(), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                codec.start()
                val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_HEIF)
                try {
                    encode(codec, muxer, details)
                    muxer.stop()
                } finally {
                    muxer.release()
                }
            } finally {
                codec.release()
            }
        }

        private fun encode(codec: MediaCodec, muxer: MediaMuxer, details: ByteArray?) {
            var track = -1
            while (received < grid.tiles) {
                ensureActive()
                feed(codec)
                val index = codec.dequeueOutputBuffer(info, WAIT_MICROS)
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    check(track < 0) { "The encoder changed its format" }
                    track = muxer.addTrack(imageFormat(codec.outputFormat))
                    muxer.start()
                    details?.let { muxer.addDetails(track, it) }
                } else if (index >= 0) {
                    movedAt = System.nanoTime()
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        check(track >= 0) { "The encoder gave no format" }
                        val data = checkNotNull(codec.getOutputBuffer(index))
                        muxer.writeSampleData(track, data, info.apply { set(offset, size, 0, 0) })
                        received++
                    }
                    codec.releaseOutputBuffer(index, false)
                }
                check(System.nanoTime() - movedAt < STUCK_NANOS) { "The encoder is stuck" }
            }
        }

        private fun feed(codec: MediaCodec) {
            if (endSent) return
            val index = codec.dequeueInputBuffer(0)
            if (index < 0) return
            movedAt = System.nanoTime()
            val time = FIRST_FRAME_MICROS + sent * 1_000_000L / TILES_PER_SECOND
            if (sent < grid.tiles) {
                pixels.load(picture, sent % grid.columns * grid.tileWidth, sent / grid.columns * grid.tileHeight)
                pixels.copyTo(checkNotNull(codec.getInputImage(index)))
                codec.queueInputBuffer(index, 0, checkNotNull(codec.getInputBuffer(index)).capacity(), time, 0)
                sent++
            } else {
                codec.queueInputBuffer(index, 0, 0, time, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                endSent = true
            }
        }

        private fun codecFormat() = MediaFormat.createVideoFormat(codecType, grid.tileWidth, grid.tileHeight).apply {
            // Every tile is a picture of its own.
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 0)
            setInteger(MediaFormat.KEY_FRAME_RATE, TILES_PER_SECOND)
            setInteger(MediaFormat.KEY_OPERATING_RATE, if (grid.tiles > 1) 120 else 30)
            setInteger(MediaFormat.KEY_COLOR_FORMAT, CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT601_NTSC)
            setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_FULL)
            setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            if (grid.isGrid) setTiles()
            if (can.hasConstantQuality) {
                val range = modes.qualityRange
                setInteger(MediaFormat.KEY_BITRATE_MODE, EncoderCapabilities.BITRATE_MODE_CQ)
                setInteger(
                    MediaFormat.KEY_QUALITY,
                    range.lower + ((range.upper - range.lower) * quality / 100.0).roundToInt()
                )
            } else {
                val constant = modes.isBitrateModeSupported(EncoderCapabilities.BITRATE_MODE_CBR)
                setInteger(
                    MediaFormat.KEY_BITRATE_MODE,
                    if (constant) EncoderCapabilities.BITRATE_MODE_CBR else EncoderCapabilities.BITRATE_MODE_VBR
                )
                val bits = grid.tileWidth * grid.tileHeight * MOST_BITS_PER_PIXEL * quality / 100 * TILES_PER_SECOND
                setInteger(MediaFormat.KEY_BIT_RATE, video.bitrateRange.clamp(bits.toInt()))
            }
        }

        /** What the file says about the whole picture, made from what the encoder says about one tile. */
        private fun imageFormat(codecOutput: MediaFormat) = codecOutput.apply {
            setString(MediaFormat.KEY_MIME, imageType)
            setInteger(MediaFormat.KEY_WIDTH, picture.width)
            setInteger(MediaFormat.KEY_HEIGHT, picture.height)
            setInteger(MediaFormat.KEY_IS_DEFAULT, 1)
            if (grid.isGrid) setTiles()
        }

        private fun MediaFormat.setTiles() {
            setInteger(MediaFormat.KEY_TILE_WIDTH, grid.tileWidth)
            setInteger(MediaFormat.KEY_TILE_HEIGHT, grid.tileHeight)
            setInteger(MediaFormat.KEY_GRID_ROWS, grid.rows)
            setInteger(MediaFormat.KEY_GRID_COLUMNS, grid.columns)
        }

        @SuppressLint("WrongConstant") // Lint does not know DETAILS_FLAG, see there.
        private fun MediaMuxer.addDetails(track: Int, details: ByteArray) {
            val buffer = ByteBuffer.allocateDirect(details.size).put(details).apply { flip() }
            writeSampleData(track, buffer, MediaCodec.BufferInfo().apply { set(0, details.size, 0, DETAILS_FLAG) })
        }
    }

    companion object {
        val Heic = TiledWriter(
            MediaFormat.MIMETYPE_VIDEO_HEVC,
            MediaFormat.MIMETYPE_IMAGE_ANDROID_HEIC,
            block = 32,
            since = Build.VERSION_CODES.P
        )
        val Avif = TiledWriter(
            MediaFormat.MIMETYPE_VIDEO_AV1,
            "image/avif",
            block = 64,
            since = Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )

        /** What the formats allow and AndroidX uses. */
        const val TILE = 512

        /**
         * Only a number for the encoder, which works as fast as it can. AndroidX passes the number of tiles, and the
         * encoder of Android 14 refuses to start with the 192 of a large photo. With the same number for every size,
         * what [PhoneCheck] finds out with a small picture also counts for a large one.
         */
        private const val TILES_PER_SECOND = 30
        private const val FIRST_FRAME_MICROS = 132L
        private const val WAIT_MICROS = 10_000L
        private const val STUCK_NANOS = 10_000_000_000L
        private const val MOST_BITS_PER_PIXEL = 3.0

        /**
         * Marks data for the file that is not part of a picture. The muxer has read it since Android 9, but the name is
         * missing in the public list of flags. AndroidX uses the number as well.
         */
        private const val DETAILS_FLAG = 16

        private val CodecCapabilities.hasConstantQuality
            get() = encoderCapabilities?.isBitrateModeSupported(EncoderCapabilities.BITRATE_MODE_CQ) == true
    }
}

/** How a picture is cut. The last tiles can reach over its edge. */
internal class TileGrid(val rows: Int, val columns: Int, val tileWidth: Int, val tileHeight: Int, val isGrid: Boolean) {
    val tiles = rows * columns
}

/** A small picture is one frame, if the encoder takes its size. */
internal fun gridFor(width: Int, height: Int, block: Int, isSupported: (Int, Int) -> Boolean): TileGrid {
    val tile = TiledWriter.TILE
    val alignedWidth = (width + block - 1) / block * block
    val single = width <= tile && height <= tile && height % 2 == 0 && isSupported(alignedWidth, height)
    return if (single) {
        TileGrid(1, 1, alignedWidth, height, isGrid = false)
    } else {
        TileGrid((height + tile - 1) / tile, (width + tile - 1) / tile, tile, tile, isGrid = true)
    }
}

/** One tile on its way from red, green and blue to the brightness and colour that video encoders take. */
internal class TilePixels(private val width: Int, private val height: Int) {
    private val pixels = IntArray(width * height)
    private val row = ByteArray(width)

    /** Beyond the edge of the picture its last pixels go on, which costs the encoder least. */
    fun load(picture: Bitmap, left: Int, top: Int) {
        val across = minOf(width, picture.width - left)
        val down = minOf(height, picture.height - top)
        picture.getPixels(pixels, 0, width, left, top, across, down)
        if (across < width) {
            for (y in 0 until down) {
                val start = y * width
                pixels.fill(pixels[start + across - 1], start + across, start + width)
            }
        }
        for (y in down until height) pixels.copyInto(pixels, y * width, (down - 1) * width, down * width)
    }

    fun copyTo(image: Image) {
        val (bright, blue, red) = image.planes
        copyBrightness(bright.buffer, bright.rowStride, bright.pixelStride)
        copyColor(blue.buffer, blue.rowStride, blue.pixelStride, BLUE)
        copyColor(red.buffer, red.rowStride, red.pixelStride, RED)
    }

    fun copyBrightness(target: ByteBuffer, rowStride: Int, pixelStride: Int) {
        for (y in 0 until height) {
            for (x in 0 until width) {
                val pixel = pixels[y * width + x]
                val sum = 19_595 * (pixel shr 16 and 0xFF) + 38_470 * (pixel shr 8 and 0xFF) + 7_471 * (pixel and 0xFF)
                row[x] = (sum + HALF shr SHIFT).toByte()
            }
            target.putRow(y * rowStride, pixelStride, width)
        }
    }

    /** One value for each square of four pixels. */
    fun copyColor(target: ByteBuffer, rowStride: Int, pixelStride: Int, weights: IntArray) {
        for (y in 0 until height / 2) {
            for (x in 0 until width / 2) {
                val first = y * 2 * width + x * 2
                var sum = 0
                for (pixel in intArrayOf(first, first + 1, first + width, first + width + 1)) {
                    val color = pixels[pixel]
                    sum += weights[0] * (color shr 16 and 0xFF) + weights[1] * (color shr 8 and 0xFF) +
                        weights[2] * (color and 0xFF)
                }
                // Four pixels, so two bits more.
                row[x] = ((sum + 2 * HALF * 2 shr SHIFT + 2) + 128).coerceIn(0, 255).toByte()
            }
            target.putRow(y * rowStride, pixelStride, width / 2)
        }
    }

    private fun ByteBuffer.putRow(start: Int, pixelStride: Int, count: Int) {
        if (pixelStride == 1) {
            position(start)
            put(row, 0, count)
        } else {
            for (x in 0 until count) put(start + x * pixelStride, row[x])
        }
    }

    companion object {
        private const val SHIFT = 16
        private const val HALF = 1 shl SHIFT - 1

        // The rules of BT.601 with the full range, times 65536.
        val BLUE = intArrayOf(-11_059, -21_709, 32_768)
        val RED = intArrayOf(32_768, -27_439, -5_329)
    }
}
