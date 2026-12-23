package com.ta7weel.engine.document

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.engine.api.PagePick
import com.ta7weel.engine.api.Quality
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Draws the pages of a PDF with Android's own renderer. The PDF must have no password. */
internal class PageRenderer(file: File) : AutoCloseable {
    private val source: ParcelFileDescriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer: PdfRenderer = try {
        PdfRenderer(source)
    } catch (e: SecurityException) {
        source.close()
        throw FileProblem(ErrorCode.PasswordNeeded, "Android finds the PDF locked", e)
    } catch (e: IOException) {
        source.close()
        throw FileProblem(ErrorCode.DamagedFile, "Android cannot read the PDF", e)
    } catch (e: RuntimeException) {
        source.close()
        throw FileProblem(ErrorCode.DamagedFile, "Android cannot read the PDF", e)
    }

    val pages: Int get() = renderer.pageCount

    /** On white paper. [scale] is the number of pixels for each point, less for a page that would be too large. */
    fun draw(page: Int, scale: (width: Int, height: Int) -> Float): Bitmap = try {
        renderer.openPage(page).use {
            val wanted = scale(it.width, it.height)
            val pixels = it.width.toDouble() * it.height * wanted * wanted
            val fitting = if (pixels > MOST_PIXELS) wanted * sqrt(MOST_PIXELS / pixels).toFloat() else wanted
            val picture = Bitmap.createBitmap(
                (it.width * fitting).roundToInt().coerceAtLeast(1),
                (it.height * fitting).roundToInt().coerceAtLeast(1),
                Bitmap.Config.ARGB_8888
            )
            picture.eraseColor(Color.WHITE)
            val matrix = Matrix().apply { setScale(fitting, fitting) }
            it.render(picture, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            picture.setHasAlpha(false)
            picture
        }
    } catch (e: RuntimeException) {
        throw FileProblem(ErrorCode.DamagedFile, "Android cannot draw a page", e)
    }

    override fun close() {
        renderer.close()
    }

    private companion object {
        /** An A4 page at 300 dots per inch has 9 million. A poster can have a hundred times that. */
        const val MOST_PIXELS = 32_000_000.0
    }
}

/** Makes one picture of every page. */
internal class PagePictures(private val checkStop: () -> Unit) {
    fun write(
        pdf: File,
        pages: List<PagePick>?,
        dotsPerInch: Int,
        format: FileFormat,
        quality: Quality,
        newFile: () -> File,
        onPage: (Int, Int) -> Unit
    ): List<File> = PageRenderer(pdf).use { renderer ->
        val picks = pages ?: List(renderer.pages) { PagePick(0, it) }
        picks.mapIndexed { index, pick ->
            checkStop()
            if (pick.page >= renderer.pages) throw IOException("The PDF has no page ${pick.page}")
            val file = newFile()
            renderer.draw(pick.page) { _, _ ->
                dotsPerInch / 72f
            }.turned(pick.turn).use { save(it, format, quality, file) }
            onPage(index + 1, picks.size)
            file
        }
    }

    private fun save(picture: Bitmap, format: FileFormat, quality: Quality, file: File) {
        val (encoder, percent) = when (format) {
            FileFormat.Png -> Bitmap.CompressFormat.PNG to 100

            FileFormat.Jpeg -> Bitmap.CompressFormat.JPEG to when (quality) {
                Quality.High -> 92
                Quality.Balanced -> 80
                Quality.Small -> 60
            }

            else -> throw FileProblem(ErrorCode.UnsupportedFormat, "Pages do not become $format")
        }
        val done = file.outputStream().buffered().use { picture.compress(encoder, percent, it) }
        if (!done) throw IOException("Android did not write the picture")
    }
}
