package com.ta7weel.engine.document

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.PorterDuff
import android.net.Uri
import android.util.Size
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.engine.api.Turn
import java.io.FileNotFoundException
import java.io.IOException
import kotlin.math.roundToInt

/** Loads pictures for a page: the right way up, on white, and never larger than the page can show. */
internal class PictureLoader(private val resolver: ContentResolver) {
    /** [box] is the room for the picture as it is seen, after [turn]. */
    fun load(uri: Uri, box: Size, turn: Turn = Turn.None): Bitmap {
        val room = if (turn.isSideways) Size(box.height, box.width) else box
        val picture = try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.isMutableRequired = true
                decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
                val scale = minOf(
                    room.width.toDouble() / info.size.width,
                    room.height.toDouble() / info.size.height
                )
                if (scale < 1) {
                    decoder.setTargetSize(
                        (info.size.width * scale).roundToInt().coerceAtLeast(1),
                        (info.size.height * scale).roundToInt().coerceAtLeast(1)
                    )
                }
            }
        } catch (e: FileNotFoundException) {
            throw FileProblem(ErrorCode.InputUnreadable, "The picture is gone", e)
        } catch (e: SecurityException) {
            throw FileProblem(ErrorCode.InputUnreadable, "The picture may not be read any more", e)
        } catch (e: IOException) {
            throw FileProblem(ErrorCode.DamagedFile, "Android cannot decode the picture", e)
        }
        if (picture.hasAlpha()) {
            Canvas(picture).drawColor(Color.WHITE, PorterDuff.Mode.DST_OVER)
            picture.setHasAlpha(false)
        }
        return picture.turned(turn)
    }
}

internal val Turn.isSideways get() = degrees % 180 != 0

/** Gives this picture back when there is nothing to turn, and frees it otherwise. */
internal fun Bitmap.turned(turn: Turn): Bitmap {
    if (turn == Turn.None) return this
    val matrix = Matrix().apply { postRotate(turn.degrees.toFloat()) }
    return use { Bitmap.createBitmap(it, 0, 0, it.width, it.height, matrix, false) }
}

/** Frees the memory at once, and not when the garbage collector comes by. */
internal inline fun <T> Bitmap.use(block: (Bitmap) -> T): T = try {
    block(this)
} finally {
    recycle()
}
