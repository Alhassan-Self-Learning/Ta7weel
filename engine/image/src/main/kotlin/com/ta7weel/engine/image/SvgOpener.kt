package com.ta7weel.engine.image

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Size
import com.caverock.androidsvg.SVG
import com.caverock.androidsvg.SVGParseException
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.engine.api.PictureOpener
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream
import kotlin.coroutines.CoroutineContext
import kotlin.math.roundToInt
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Draws an SVG. It has lines and no pixels, so it can have any size without getting blurred.
 *
 * Nothing outside the file is loaded, neither pictures nor fonts, because AndroidSVG only does that with a helper that
 * it is not given here.
 */
internal class SvgOpener(private val resolver: ContentResolver, private val patience: Duration = 1.minutes) :
    PictureOpener {
    override val format = FileFormat.Svg

    override suspend fun isPossible() = true

    override suspend fun open(uri: Uri, longestSide: Int?, result: File) {
        val drawing = try {
            // Asking for the size fails when there is no drawing in the file.
            SVG.getFromString(withoutEntities(read(uri))).also { it.documentWidth }
        } catch (e: SVGParseException) {
            throw FileProblem(ErrorCode.DamagedFile, "The drawing cannot be understood", e)
        } catch (e: IllegalArgumentException) {
            throw FileProblem(ErrorCode.DamagedFile, "There is no drawing in the file", e)
        } catch (e: RuntimeException) {
            // Android's reader of XML does this for a name that begins with an unknown prefix.
            throw FileProblem(ErrorCode.DamagedFile, "The drawing cannot be read", e)
        } catch (e: StackOverflowError) {
            throw FileProblem(ErrorCode.DamagedFile, "The drawing is nested too deeply", e)
        }
        val box: RectF? = drawing.documentViewBox
        val natural = when {
            drawing.documentWidth > 0 && drawing.documentHeight > 0 -> drawing.documentWidth to drawing.documentHeight
            box != null && box.width() > 0 && box.height() > 0 -> box.width() to box.height()
            else -> NO_SIZE to NO_SIZE
        }
        // Many icons say that they are 24 pixels wide, and nobody wants a picture of that size.
        val longest = maxOf(natural.first, natural.second)
        val side = (longestSide ?: longest.roundToInt().coerceAtLeast(USUAL_SIDE)).coerceAtMost(MOST_SIDE)
        val size = Size(
            (natural.first * side / longest).roundToInt().coerceAtLeast(1),
            (natural.second * side / longest).roundToInt().coerceAtLeast(1)
        )
        if (box == null) drawing.setDocumentViewBox(0f, 0f, natural.first, natural.second)
        drawing.setDocumentWidth("100%")
        drawing.setDocumentHeight("100%")
        Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888).use { picture ->
            val canvas = StoppableCanvas(picture, currentCoroutineContext(), patience)
            try {
                drawing.renderToCanvas(canvas, RectF(0f, 0f, size.width.toFloat(), size.height.toFloat()))
            } catch (e: CancellationException) {
                throw e
            } catch (e: RuntimeException) {
                throw FileProblem(ErrorCode.DamagedFile, "The drawing cannot be drawn", e)
            } catch (e: StackOverflowError) {
                throw FileProblem(ErrorCode.DamagedFile, "The drawing is nested too deeply", e)
            }
            result.outputStream().use {
                if (!picture.compress(Bitmap.CompressFormat.PNG, 100, it)) throw IOException("No picture was written")
            }
        }
    }

    private fun read(uri: Uri): String = try {
        val file = resolver.openFileDescriptor(uri, "r") ?: throw IOException("Nothing to open")
        ParcelFileDescriptor.AutoCloseInputStream(file).buffered().use { stream ->
            stream.mark(2)
            val packed = stream.read() == GZIP_FIRST && stream.read() == GZIP_SECOND
            stream.reset()
            val plain = if (packed) GZIPInputStream(stream) else stream
            val bytes = plain.readAtMost(MOST_BYTES + 1)
            if (bytes.size > MOST_BYTES) throw FileProblem(ErrorCode.TooLarge, "The drawing is too large")
            String(bytes, charsetOf(bytes))
        }
    } catch (e: FileProblem) {
        throw e
    } catch (e: SecurityException) {
        throw FileProblem(ErrorCode.InputUnreadable, "The drawing may not be read any more", e)
    } catch (e: IOException) {
        throw FileProblem(ErrorCode.InputUnreadable, "The drawing cannot be read", e)
    }

    private fun InputStream.readAtMost(most: Int): ByteArray {
        val all = ByteArrayOutputStream()
        val part = ByteArray(64 * 1024)
        while (all.size() < most) {
            val count = read(part, 0, minOf(part.size, most - all.size()))
            if (count < 0) break
            all.write(part, 0, count)
        }
        return all.toByteArray()
    }

    private fun charsetOf(bytes: ByteArray) = when {
        bytes.size < 2 -> Charsets.UTF_8
        bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> Charsets.UTF_16
        bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> Charsets.UTF_16
        else -> Charsets.UTF_8
    }

    companion object {
        private const val USUAL_SIDE = 1024
        private const val MOST_SIDE = 4096
        private const val NO_SIZE = 512f
        private const val MOST_BYTES = 20_000_000
        private const val GZIP_FIRST = 0x1F
        private const val GZIP_SECOND = 0x8B
        private const val DOCTYPE = "<!DOCTYPE"

        /** Illustrator writes about ten. */
        private const val MOST_NAMES = 100
        private val entity = Regex("""<!ENTITY\s+([\w.-]+)\s+(?:"([^"]*)"|'([^']*)')\s*>""")
        private val head = Regex("""$DOCTYPE[^\[>]*(\[[^\]]*])?\s*>""")

        /**
         * Old versions of Illustrator write short names for long addresses at the top. Here they become plain text,
         * once and without names inside of names, because a small file can use those to become endlessly large.
         */
        internal fun withoutEntities(text: String): String {
            val doctype = head.matchAt(text, text.indexOf(DOCTYPE).coerceAtLeast(0)) ?: return text
            var plain = text.removeRange(doctype.range)
            for (found in entity.findAll(doctype.value).take(MOST_NAMES)) {
                val value = found.groupValues[2] + found.groupValues[3]
                val uses = plain.split("&${found.groupValues[1]};").size - 1
                val isHarmless = '&' !in value && '<' !in value
                if (isHarmless && plain.length + uses.toLong() * value.length <= MOST_BYTES) {
                    plain = plain.replace("&${found.groupValues[1]};", value)
                }
            }
            return plain
        }
    }
}

/**
 * A small drawing can repeat itself a million times over, and AndroidSVG never asks whether it should go on. It saves
 * the canvas before each piece, so that is where the work stops.
 */
private class StoppableCanvas(picture: Bitmap, private val context: CoroutineContext, longest: Duration) :
    Canvas(picture) {
    private val end = System.nanoTime() + longest.inWholeNanoseconds

    override fun save(): Int {
        context.ensureActive()
        if (System.nanoTime() > end) throw FileProblem(ErrorCode.TooLarge, "The drawing never ends")
        return super.save()
    }
}
