package com.ta7weel.engine.api

import android.graphics.ImageDecoder
import android.util.Base64
import com.ta7weel.core.model.FileFormat
import java.io.IOException
import java.nio.ByteBuffer

/** Which pictures Android opens on this phone. */
object PhonePictures {
    fun canOpen(format: FileFormat): Boolean =
        ImageDecoder.isMimeTypeSupported(format.mimeType) || (format == FileFormat.Avif && opensAvif)

    /** Android 13 can say no although it opens these files, so a small one is tried. */
    private val opensAvif by lazy {
        try {
            val bytes = ByteBuffer.wrap(Base64.decode(SMALL_AVIF, Base64.DEFAULT))
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(bytes)) { decoder, _, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }.recycle()
            true
        } catch (_: IOException) {
            false
        }
    }

    /** 16 red pixels on each side. */
    private const val SMALL_AVIF =
        "AAAAIGZ0eXBhdmlmAAAAAGF2aWZtaWYxbWlhZk1BMUIAAADrbWV0YQAAAAAAAAAhaGRscgAAAAAAAAAAcGljdAAAAAAAAAAA" +
            "AAAAAAAAAAAOcGl0bQAAAAAAAQAAAB5pbG9jAAAAAEQAAAEAAQAAAAEAAAETAAAAKAAAAChpaW5mAAAAAAABAAAAGmluZmUC" +
            "AAAAAAEAAGF2MDFDb2xvcgAAAABqaXBycAAAAEtpcGNvAAAAFGlzcGUAAAAAAAAAEAAAABAAAAAQcGl4aQAAAAADCAgIAAAA" +
            "DGF2MUOBAAwAAAAAE2NvbHJuY2x4AAEADQAGgAAAABdpcG1hAAAAAAAAAAEAAQQBAoMEAAAAMG1kYXQSAAoJGAz/2yAhoNCA" +
            "MhkXh4eGIYAAZQAAAAA61vXQxKEJbS2KBLGD"
}
