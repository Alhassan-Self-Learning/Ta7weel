package com.ta7weel.engine.ffmpeg

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.net.Uri
import android.util.Size
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.MediaKind
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.PhonePictures
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Turns pictures of any kind into frames of one size, for a GIF or a moving WebP. Android reads them, so FFmpeg does
 * not have to know HEIC or AVIF.
 */
internal class PictureFrames(private val context: Context, private val options: ConversionOptions) {
    /** The first picture decides the shape. The others are put in the middle of it, on white. */
    suspend fun write(pictures: List<Uri>, output: File, onDone: (Int) -> Unit) {
        val size = decode(pictures.first()) { it }.let { first ->
            first.use { Size(it.width, it.height) }
        }
        val frame = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
        frame.use {
            output.outputStream().buffered().use { stream ->
                pictures.forEachIndexed { index, uri ->
                    currentCoroutineContext().ensureActive()
                    val canvas = Canvas(frame)
                    canvas.drawColor(Color.WHITE)
                    decode(uri) { it.fitInto(size) }.use { picture ->
                        val left = (size.width - picture.width) / 2
                        val top = (size.height - picture.height) / 2
                        val place = Rect(left, top, left + picture.width, top + picture.height)
                        canvas.drawBitmap(picture, null, place, null)
                    }
                    if (!frame.compress(Bitmap.CompressFormat.PNG, 100, stream)) throw IOException("No frame")
                    onDone(index + 1)
                }
            }
        }
    }

    /** [wanted] gets the size after the longest side was limited. */
    private fun decode(uri: Uri, wanted: (Size) -> Size): Bitmap = try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            val longest = options.longestSide ?: Recipes.USUAL_MOVING_SIDE
            val size = wanted(info.size.fitInto(Size(longest, longest)))
            if (size != info.size) decoder.setTargetSize(size.width, size.height)
        }
    } catch (e: SecurityException) {
        throw FileProblem(ErrorCode.InputUnreadable, "A picture may not be read any more", e)
    } catch (e: IOException) {
        throw FileProblem(ErrorCode.DamagedFile, "Android cannot decode a picture", e)
    }

    /** Nothing gets larger. */
    private fun Size.fitInto(room: Size): Size {
        val scale = minOf(1.0, room.width / width.toDouble(), room.height / height.toDouble())
        return Size((width * scale).roundToInt().coerceAtLeast(1), (height * scale).roundToInt().coerceAtLeast(1))
    }

    private inline fun <T> Bitmap.use(block: (Bitmap) -> T): T = try {
        block(this)
    } finally {
        recycle()
    }

    companion object {
        fun readable(): Set<FileFormat> = FileFormat.entries
            .filter { it.kind == MediaKind.Image && PhonePictures.canOpen(it) }
            .toSet()
    }
}
