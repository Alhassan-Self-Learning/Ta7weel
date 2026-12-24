package com.ta7weel.app

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaMuxer
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.random.Random

/** Makes files as large as those of a phone, from next to nothing. They are in the downloads until [delete]. */
internal class SpeedSamples(private val context: Context) {
    private val made = mutableListOf<Uri>()

    private fun newFile(name: String): Uri {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "speed-${System.currentTimeMillis()}-$name")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Ta7weel speed test")
        }
        val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        return checkNotNull(uri) { "Android did not take $name" }.also { made += it }
    }

    fun delete() {
        made.forEach { context.contentResolver.delete(it, null, null) }
        made.clear()
    }

    /** 48 megapixels with the grain of a real photo, about 20 MB. */
    fun photo(): Uri {
        val picture = Bitmap.createBitmap(8000, 6000, Bitmap.Config.RGB_565)
        val canvas = Canvas(picture)
        val colors = intArrayOf(0xFF1B4F72.toInt(), 0xFFF5CBA7.toInt(), 0xFF145A32.toInt())
        val sky = LinearGradient(0f, 0f, 8000f, 6000f, colors, null, Shader.TileMode.CLAMP)
        canvas.drawPaint(Paint().apply { shader = sky })
        val random = Random(1)
        val grain = Bitmap.createBitmap(
            IntArray(GRAIN * GRAIN) { Color.argb(40, random.nextInt(256), random.nextInt(256), random.nextInt(256)) },
            GRAIN,
            GRAIN,
            Bitmap.Config.ARGB_8888
        )
        canvas.drawPaint(
            Paint().apply { shader = BitmapShader(grain, Shader.TileMode.REPEAT, Shader.TileMode.MIRROR) }
        )
        val uri = newFile("48-megapixels.jpg")
        checkNotNull(context.contentResolver.openOutputStream(uri)).buffered().use {
            picture.compress(Bitmap.CompressFormat.JPEG, 92, it)
        }
        picture.recycle()
        return uri
    }

    /** The sample of three seconds in 1080p, again and again. */
    fun video(name: String, seconds: Int): Uri = repeat(name, fill = 0) { micros, _ -> micros >= seconds * SECOND }

    /** As many bytes for each second as a phone records, and then as long as it has to be. */
    fun largeVideo(name: String, bytes: Long): Uri = repeat(name, FRAME_BYTES) { _, written -> written >= bytes }

    private fun repeat(name: String, fill: Int, isDone: (micros: Long, bytes: Long) -> Boolean): Uri {
        val uri = newFile(name)
        val file = context.contentResolver.openFileDescriptor(uri, "rw") ?: throw IOException("Nothing to write to")
        file.use {
            val muxer = MediaMuxer(it.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val extractor = MediaExtractor()
            context.assets.openFd(SAMPLE).use(extractor::setDataSource)
            val tracks = List(extractor.trackCount) { track ->
                extractor.selectTrack(track)
                muxer.addTrack(extractor.getTrackFormat(track))
            }
            muxer.start()
            val buffer = ByteBuffer.allocate(BUFFER)
            val info = MediaCodec.BufferInfo()
            var start = 0L
            var written = 0L
            while (!isDone(start, written)) {
                extractor.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                while (true) {
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) break
                    val isPicture = extractor.sampleTrackIndex == 0
                    val filled = if (isPicture && size < fill) buffer.fillUp(size, fill) else size
                    info.set(0, filled, start + extractor.sampleTime, extractor.sampleFlags and KEY_FRAME)
                    muxer.writeSampleData(tracks[extractor.sampleTrackIndex], buffer, info)
                    written += filled
                    extractor.advance()
                }
                start += LENGTH
            }
            extractor.release()
            muxer.stop()
            muxer.release()
        }
        return uri
    }

    /** H.264 has a piece that means nothing, for exactly this. Returns the new size. */
    private fun ByteBuffer.fillUp(size: Int, wanted: Int): Int {
        // The extractor ends the buffer where the picture ends.
        limit(wanted)
        val head = byteArrayOf(0, 0, 0, 1, 12)
        for (index in size until wanted) put(index, FILLER)
        head.forEachIndexed { index, byte -> put(size + index, byte) }
        put(wanted - 1, 0x80.toByte())
        return wanted
    }

    private companion object {
        const val SAMPLE = "samples/clip-1080p.mp4"
        const val SECOND = 1_000_000L
        const val LENGTH = 3 * SECOND
        const val GRAIN = 512
        const val BUFFER = 1_000_000

        /** 17 megabits in a second, with 30 pictures. */
        const val FRAME_BYTES = 70_000
        const val FILLER: Byte = -1
        const val KEY_FRAME = MediaCodec.BUFFER_FLAG_KEY_FRAME
    }
}
