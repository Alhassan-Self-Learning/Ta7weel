package com.ta7weel.engine.image

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Size
import androidx.exifinterface.media.ExifInterface
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import kotlin.math.roundToInt

/** Reads pictures the way up they are meant to be seen, whatever way the camera was held. */
internal class PictureReader(private val resolver: ContentResolver) {
    class Header(val size: Size, val mimeType: String, val moving: Boolean)

    /** Carries the header out of Android's decoder before it reads the picture itself. */
    private class HeaderRead(val header: Header) : RuntimeException(null, null, false, false)

    fun header(uri: Uri): Header = try {
        decode(uri) { info -> throw HeaderRead(Header(info.size, info.mimeType, info.isAnimated)) }
        error("Android decoded a picture without a header")
    } catch (e: HeaderRead) {
        e.header
    }

    /** True when the camera was held another way than the picture is stored. Android then needs a second picture. */
    fun isTurned(uri: Uri): Boolean = try {
        val orientation = openStream(uri)?.use {
            ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_UNDEFINED)
        }
        orientation != null &&
            orientation != ExifInterface.ORIENTATION_UNDEFINED &&
            orientation != ExifInterface.ORIENTATION_NORMAL
    } catch (_: IOException) {
        false
    }

    /** Never loads more than [size] needs. A picture that ends early is an error, and not half a picture. */
    fun read(uri: Uri, size: Size, keepColors: Boolean, mutable: Boolean): Bitmap = decode(uri) { info ->
        // Encoders need the pixels themselves, and not a copy on the graphics chip.
        allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        isMutableRequired = mutable
        if (info.size != size) setTargetSize(size.width, size.height)
        if (!keepColors || info.colorSpace.isHdr()) setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
    }

    /** Opens a result again. Throws when it is not what it should be. */
    fun requireWhole(file: File, format: FileFormat, size: Size) {
        val uri = Uri.fromFile(file)
        try {
            val header = header(uri)
            if (header.mimeType !in format.names || header.size != size) {
                throw IOException("Found ${header.mimeType} with ${header.size} in place of $format with $size")
            }
            decode(uri) { info ->
                allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                setTargetSampleSize((maxOf(info.size.width, info.size.height) / PREVIEW_SIDE).coerceAtLeast(1))
            }.recycle()
        } catch (e: IOException) {
            throw FileProblem(ErrorCode.Unknown, "The result is not a whole picture", e)
        }
    }

    fun openStream(uri: Uri): InputStream? =
        resolver.openFileDescriptor(uri, "r")?.let(ParcelFileDescriptor::AutoCloseInputStream)

    private fun decode(uri: Uri, setUp: ImageDecoder.(ImageDecoder.ImageInfo) -> Unit): Bitmap = try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ -> decoder.setUp(info) }
    } catch (e: FileNotFoundException) {
        throw FileProblem(ErrorCode.InputUnreadable, "The picture is gone", e)
    } catch (e: SecurityException) {
        throw FileProblem(ErrorCode.InputUnreadable, "The picture may not be read any more", e)
    } catch (e: IOException) {
        throw FileProblem(ErrorCode.DamagedFile, "Android cannot decode the picture", e)
    }

    /** Pictures for very bright screens look washed out or too dark in apps that do not expect them. */
    private fun ColorSpace?.isHdr() = this != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
        (this == ColorSpace.get(ColorSpace.Named.BT2020_HLG) || this == ColorSpace.get(ColorSpace.Named.BT2020_PQ))

    /** Android calls HEIC by the name of its family. */
    private val FileFormat.names get() = if (this == FileFormat.Heic) setOf("image/heif", mimeType) else setOf(mimeType)

    private companion object {
        /** Enough to go through the whole file. */
        const val PREVIEW_SIDE = 512
    }
}

/** The same shape with the longer side at most [longestSide]. Nothing gets larger. */
internal fun Size.fitInto(longestSide: Int?): Size {
    val longest = maxOf(width, height)
    return if (longestSide == null || longest <= longestSide) this else scaledBy(longestSide.toDouble() / longest)
}

internal fun Size.scaledBy(factor: Double) =
    Size((width * factor).roundToInt().coerceAtLeast(1), (height * factor).roundToInt().coerceAtLeast(1))
