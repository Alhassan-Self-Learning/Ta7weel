package com.ta7weel.engine.image

import android.graphics.Bitmap
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.ta7weel.engine.api.ConversionOptions
import java.io.File
import java.io.IOException

/**
 * What a photo says about itself, and is allowed to keep.
 *
 * Android writes only the pixels, so a result starts without any of this. Only the values listed here are copied.
 * Everything else is gone for good: names, serial numbers, previews and the makers' own notes, which can all hold a
 * place as well.
 */
internal class PictureDetails private constructor(private val values: Map<String, String>) {
    /** For the formats that Android's helper can change in place. */
    fun addTo(file: File) {
        if (values.isEmpty()) return
        ExifInterface(file).apply {
            values.forEach { (name, value) -> setAttribute(name, value) }
            saveAttributes()
        }
    }

    /** The same as one block of bytes, for the formats that get it while they are written. */
    fun toBlock(folder: File): ByteArray? {
        if (values.isEmpty()) return null
        val carrier = File.createTempFile("details", null, folder)
        try {
            Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).use { dot ->
                carrier.outputStream().use { dot.compress(Bitmap.CompressFormat.JPEG, 50, it) }
            }
            addTo(carrier)
            return findBlock(carrier.readBytes())
        } finally {
            carrier.delete()
        }
    }

    companion object {
        val none = PictureDetails(emptyMap())

        private val location = listOf(
            ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF,
            ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
            ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF,
            ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP,
            ExifInterface.TAG_GPS_IMG_DIRECTION, ExifInterface.TAG_GPS_IMG_DIRECTION_REF
        )
        private val dateAndCamera = listOf(
            ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED,
            ExifInterface.TAG_OFFSET_TIME, ExifInterface.TAG_OFFSET_TIME_ORIGINAL,
            ExifInterface.TAG_OFFSET_TIME_DIGITIZED,
            ExifInterface.TAG_SUBSEC_TIME, ExifInterface.TAG_SUBSEC_TIME_ORIGINAL,
            ExifInterface.TAG_SUBSEC_TIME_DIGITIZED,
            ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_LENS_MAKE, ExifInterface.TAG_LENS_MODEL,
            ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
            ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, ExifInterface.TAG_FLASH,
            ExifInterface.TAG_WHITE_BALANCE, ExifInterface.TAG_EXPOSURE_BIAS_VALUE, ExifInterface.TAG_METERING_MODE
        )

        fun read(reader: PictureReader, uri: Uri, options: ConversionOptions): PictureDetails {
            val wanted = (if (options.keepLocation) location else emptyList()) +
                (if (options.keepDetails) dateAndCamera else emptyList())
            if (wanted.isEmpty()) return none
            val values = try {
                reader.openStream(uri)?.use { stream ->
                    val all = ExifInterface(stream)
                    wanted.mapNotNull { name -> all.getAttribute(name)?.let { name to it } }.toMap()
                }
            } catch (_: IOException) {
                // Not every picture has any, and not every version of Android can look for them in AVIF.
                null
            }
            return PictureDetails(values.orEmpty())
        }

        private val start = "Exif\u0000\u0000".encodeToByteArray()

        /** Goes from part to part of a JPEG file until it finds the one with the details. */
        internal fun findBlock(jpeg: ByteArray): ByteArray? {
            fun at(index: Int) = jpeg[index].toInt() and 0xFF
            var position = 2
            while (position + 4 <= jpeg.size && at(position) == 0xFF && at(position + 1) != 0xDA) {
                val length = at(position + 2) shl 8 or at(position + 3)
                val content = position + 4
                val end = position + 2 + length
                if (at(position + 1) == 0xE1 && end <= jpeg.size && content + start.size <= end &&
                    start.indices.all { jpeg[content + it] == start[it] }
                ) {
                    return jpeg.copyOfRange(content, end)
                }
                position = end
            }
            return null
        }
    }
}
