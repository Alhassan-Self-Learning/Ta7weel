package com.ta7weel.engine.image

import android.graphics.Bitmap
import android.os.Build
import com.ta7weel.core.model.FileFormat
import com.ta7weel.engine.api.Quality
import java.io.File
import java.io.IOException
import java.io.OutputStream

/** Writes pictures in one format. */
internal interface PictureWriter {
    /** True when it depends on the maker of the phone whether this works. */
    val variesByPhone: Boolean

    /** False when it cannot work, and needs no try. */
    val isPossible: Boolean

    /** More pixels than this on one side do not fit into the format. */
    val longestSide: Int

    /** What it needs besides the picture. */
    val bytesPerPixel: Double
    val keepsAlpha: Boolean

    /** False when the format always gets the colours that every screen can show. */
    val keepsColors: Boolean

    /** The ones worth trying for a certain file size. The numbers mean something else in every format. */
    val qualities: IntRange

    fun percentFor(quality: Quality): Int

    /** Calls [ensureActive] often. It throws when the work was cancelled. */
    fun write(picture: Bitmap, quality: Int, details: PictureDetails, file: File, ensureActive: () -> Unit)
}

internal fun pictureWriters(): Map<FileFormat, PictureWriter> = mapOf(
    FileFormat.Jpeg to JpegWriter,
    FileFormat.Png to PngWriter,
    FileFormat.WebP to WebPWriter,
    FileFormat.Heic to TiledWriter.Heic,
    FileFormat.Avif to TiledWriter.Avif
)

private object JpegWriter : AndroidWriter() {
    override val longestSide = 65_500
    override val keepsAlpha = false
    override val qualities = 40..95
    override val format get() = Bitmap.CompressFormat.JPEG

    override fun percentFor(quality: Quality) = when (quality) {
        Quality.High -> 92
        Quality.Balanced -> 80
        Quality.Small -> 60
    }
}

/** Keeps every pixel as it is, so there is nothing to choose. */
private object PngWriter : AndroidWriter() {
    override val longestSide = 1_000_000
    override val keepsAlpha = true
    override val qualities = 100..100
    override val format get() = Bitmap.CompressFormat.PNG

    override fun percentFor(quality: Quality) = 100
}

private object WebPWriter : AndroidWriter() {
    override val longestSide = 16_383

    /** Two copies: the colours without gaps, and then the brightness and colour apart. */
    override val bytesPerPixel = 4.5
    override val keepsAlpha = true
    override val qualities = 40..95

    @Suppress("DEPRECATION")
    override val format
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            Bitmap.CompressFormat.WEBP
        }

    override fun percentFor(quality: Quality) = when (quality) {
        Quality.High -> 90
        Quality.Balanced -> 78
        Quality.Small -> 55
    }
}

/** The formats Android writes by itself on every phone. It keeps the colour profile. */
private abstract class AndroidWriter : PictureWriter {
    protected abstract val format: Bitmap.CompressFormat
    override val variesByPhone = false
    override val isPossible = true
    override val bytesPerPixel = 0.0
    override val keepsColors = true

    override fun write(picture: Bitmap, quality: Int, details: PictureDetails, file: File, ensureActive: () -> Unit) {
        GuardedStream(file.outputStream().buffered(), ensureActive).use { stream ->
            if (!picture.compress(format, quality, stream)) {
                throw stream.problem ?: IOException("Android could not write the picture")
            }
        }
        ensureActive()
        details.addTo(file)
    }
}

/** Ends the writing when the work is cancelled. Android swallows what a stream throws, so [problem] keeps it. */
private class GuardedStream(private val target: OutputStream, private val ensureActive: () -> Unit) : OutputStream() {
    var problem: Exception? = null
        private set

    override fun write(byte: Int) = guarded { target.write(byte) }

    override fun write(bytes: ByteArray, offset: Int, length: Int) = guarded { target.write(bytes, offset, length) }

    override fun flush() = guarded { target.flush() }

    override fun close() = target.close()

    private inline fun guarded(block: () -> Unit) {
        try {
            ensureActive()
            block()
        } catch (e: Exception) {
            problem = problem ?: e
            throw e
        }
    }
}
