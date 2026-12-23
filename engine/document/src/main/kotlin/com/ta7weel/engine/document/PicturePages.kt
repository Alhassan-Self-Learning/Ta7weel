package com.ta7weel.engine.document

import android.graphics.Bitmap
import android.net.Uri
import android.util.Size
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.engine.api.DocumentOptions
import com.ta7weel.engine.api.PageMargin
import com.ta7weel.engine.api.PagePick
import com.ta7weel.engine.api.Paper
import com.ta7weel.engine.api.Quality
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

/**
 * Puts each picture on a page of its own.
 *
 * Every picture is encoded anew. The file therefore holds nothing about where and when a photo was taken, and only one
 * picture is in memory at any time.
 */
internal class PicturePages(private val files: PdfFiles, private val loader: PictureLoader) {
    /** Returns the number of pages. */
    fun write(
        pictures: List<Uri>,
        order: List<PagePick>?,
        options: DocumentOptions,
        quality: Quality,
        output: File,
        onPage: (Int, Int) -> Unit
    ): Int {
        val pages = order ?: pictures.indices.map { PagePick(it, 0) }
        val margin = (options.margin ?: PageMargin.Narrow).points
        files.new().use { document ->
            pages.forEachIndexed { index, pick ->
                val uri = pictures.getOrNull(pick.file) ?: throw IOException("There is no picture ${pick.file}")
                loader.load(uri, room(options.paper, margin, quality), pick.turn).use {
                    document.addPicture(it, options.paper, margin, quality)
                }
                onPage(index + 1, pages.size)
            }
            files.save(document, output)
        }
        return pages.size
    }

    /** Pictures may lie on their side, so both sides of the box get the longer side of the paper. */
    private fun room(paper: Paper, margin: Int, quality: Quality): Size {
        val side = (paper.height - 2 * margin) * quality.dotsPerInch / POINTS_PER_INCH
        return Size(side, side)
    }

    private fun PDDocument.addPicture(picture: Bitmap, paper: Paper, margin: Int, quality: Quality) {
        val lies = picture.width > picture.height
        val box = if (paper == Paper.Picture) {
            val scale = (paper.height - 2f * margin) / maxOf(picture.width, picture.height)
            PDRectangle(picture.width * scale + 2 * margin, picture.height * scale + 2 * margin)
        } else if (lies) {
            PDRectangle(paper.height.toFloat(), paper.width.toFloat())
        } else {
            PDRectangle(paper.width.toFloat(), paper.height.toFloat())
        }
        val scale = minOf((box.width - 2 * margin) / picture.width, (box.height - 2 * margin) / picture.height)
        val width = picture.width * scale
        val height = picture.height * scale
        val bytes = ByteArrayOutputStream()
        if (!picture.compress(Bitmap.CompressFormat.JPEG, quality.percent, bytes)) {
            throw FileProblem(ErrorCode.Unknown, "Android did not encode the picture")
        }
        val page = PDPage(box)
        addPage(page)
        PDPageContentStream(this, page).use {
            val image = JPEGFactory.createFromByteArray(this, bytes.toByteArray())
            it.drawImage(image, (box.width - width) / 2, (box.height - height) / 2, width, height)
        }
    }

    private companion object {
        const val POINTS_PER_INCH = 72

        val Quality.dotsPerInch
            get() = when (this) {
                Quality.High -> 300
                Quality.Balanced -> 200
                Quality.Small -> 110
            }

        val Quality.percent
            get() = when (this) {
                Quality.High -> 92
                Quality.Balanced -> 80
                Quality.Small -> 60
            }
    }
}
