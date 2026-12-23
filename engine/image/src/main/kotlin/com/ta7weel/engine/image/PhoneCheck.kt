package com.ta7weel.engine.image

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.util.Log
import com.ta7weel.core.model.FileFormat
import com.ta7weel.engine.api.Quality
import java.io.File
import java.io.IOException
import kotlin.math.abs
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

/**
 * Finds out what this phone can read and write.
 *
 * The list of codecs says what a phone claims. HEIC and AVIF depend on its maker, so both are tried with a small
 * picture, and are offered only if it comes back looking the same.
 */
internal class PhoneCheck(private val reader: PictureReader, private val folder: File) {
    fun readable(): Set<FileFormat> = setOf(
        FileFormat.Jpeg,
        FileFormat.Png,
        FileFormat.WebP,
        FileFormat.Heic,
        FileFormat.Avif,
        FileFormat.Gif,
        FileFormat.Bmp
    ).filter { ImageDecoder.isMimeTypeSupported(it.mimeType) }.toSet()

    suspend fun writable(writers: Map<FileFormat, PictureWriter>): Set<FileFormat> =
        writers.filter { (format, writer) ->
            format in always || (isPossible(format) && worksInTime(format, writer))
        }.keys

    /** The answer is kept for months, and an encoder can be busy with another app's video for a moment. */
    private suspend fun worksInTime(format: FileFormat, writer: PictureWriter): Boolean {
        if (works(format, writer)) return true
        delay(PAUSE_MS)
        return works(format, writer)
    }

    /** Android 14 is the first that puts AV1 pictures into a file. */
    private fun isPossible(format: FileFormat) =
        format != FileFormat.Avif || Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE

    private suspend fun works(format: FileFormat, writer: PictureWriter): Boolean {
        val context = currentCoroutineContext()
        val file = File.createTempFile("check", ".${format.extension}", folder)
        return try {
            fourColors().use { picture ->
                writer.write(picture, writer.percentFor(Quality.High), PictureDetails.none, file) {
                    context.ensureActive()
                }
                reader.requireWhole(file, format, picture.size)
                reader.read(Uri.fromFile(file), picture.size, keepColors = false, mutable = false).use { looksLike(it) }
            }
        } catch (e: IOException) {
            // No codec for it, or one that does not do what it says.
            Log.i("Ta7weelImages", "$format is not offered: ${e.message}")
            false
        } catch (e: RuntimeException) {
            context.ensureActive()
            Log.w("Ta7weelImages", "$format is not offered: ${e.javaClass.name}")
            false
        } finally {
            file.delete()
        }
    }

    /** Needs more than one tile in both directions. */
    private fun fourColors(): Bitmap = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888).apply {
        val canvas = Canvas(this)
        val half = SIDE / 2f
        colors.forEachIndexed { index, color ->
            val left = index % 2 * half
            val top = index / 2 * half
            canvas.drawRect(left, top, left + half, top + half, Paint().apply { this.color = color })
        }
    }

    private fun looksLike(picture: Bitmap): Boolean = colors.withIndex().all { (index, color) ->
        val found = picture.getPixel(SIDE / 4 + index % 2 * SIDE / 2, SIDE / 4 + index / 2 * SIDE / 2)
        listOf<(Int) -> Int>(Color::red, Color::green, Color::blue).all { abs(it(found) - it(color)) <= TOLERANCE }
    }

    private companion object {
        val always = setOf(FileFormat.Jpeg, FileFormat.Png, FileFormat.WebP)
        const val PAUSE_MS = 500L
        const val SIDE = 640
        const val TOLERANCE = 24
        val colors = listOf(
            Color.rgb(200, 60, 50),
            Color.rgb(60, 170, 80),
            Color.rgb(50, 80, 190),
            Color.rgb(230, 230, 220)
        )
    }
}
