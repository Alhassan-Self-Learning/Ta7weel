package com.ta7weel.engine.ffmpeg

import android.content.ContentResolver
import android.net.Uri
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.ErrorCode
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/** Reads the one thing about a TIFF that FFmpeg gets wrong without saying so: whether it holds a JPEG. */
internal object TiffHeader {
    fun isJpegInside(resolver: ContentResolver, uri: Uri): Boolean = try {
        val file = resolver.openFileDescriptor(uri, "r") ?: throw IOException("Nothing to open")
        file.use { FileInputStream(it.fileDescriptor).channel.use(::compression) in jpeg }
    } catch (e: SecurityException) {
        throw FileProblem(ErrorCode.InputUnreadable, "The picture may not be read any more", e)
    } catch (e: IOException) {
        throw FileProblem(ErrorCode.InputUnreadable, "The picture is gone", e)
    }

    /** The number for the compression of the first picture. Null when the file does not say, or is damaged. */
    internal fun compression(file: FileChannel): Int? {
        val start = file.bytes(0, HEADER_BYTES) ?: return null
        when (start.getShort(0).toInt()) {
            LITTLE_END -> start.order(ByteOrder.LITTLE_ENDIAN)
            BIG_END -> Unit
            else -> return null
        }
        val list = start.getInt(LIST_AT).toLong() and 0xFFFFFFFF
        val count = file.bytes(list, 2)?.order(start.order())?.getShort(0)?.toInt()?.and(0xFFFF) ?: return null
        val entries = file.bytes(list + 2, count * ENTRY_BYTES)?.order(start.order()) ?: return null
        val entry = (0 until count).map { it * ENTRY_BYTES }.find { entries.getShort(it).toInt() == COMPRESSION }
        return entry?.let { entries.getShort(it + VALUE_AT).toInt() and 0xFFFF }
    }

    private fun FileChannel.bytes(from: Long, count: Int): ByteBuffer? {
        val buffer = ByteBuffer.allocate(count)
        while (buffer.hasRemaining()) if (read(buffer, from + buffer.position()) < 0) return null
        return buffer
    }

    private const val HEADER_BYTES = 8
    private const val LITTLE_END = 0x4949
    private const val BIG_END = 0x4D4D
    private const val LIST_AT = 4
    private const val ENTRY_BYTES = 12
    private const val VALUE_AT = 8
    private const val COMPRESSION = 259
    private val jpeg = setOf(6, 7)
}
