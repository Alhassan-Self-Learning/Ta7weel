package com.ta7weel.feature.library

import android.content.ContentResolver
import android.graphics.Bitmap
import android.net.Uri
import android.os.CancellationSignal
import android.util.LruCache
import android.util.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.net.toUri
import com.ta7weel.core.database.OutputEntity
import com.ta7weel.core.model.MediaKind
import java.io.IOException
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * Small pictures of files. Android makes and stores them itself, so this only asks for them and keeps the last ones.
 *
 * Fast scrolling asks for far more than anyone sees. Whatever leaves the screen is cancelled.
 */
internal class Thumbnails(private val resolver: ContentResolver) {
    private val workers = Dispatchers.IO.limitedParallelism(AT_ONCE)
    private val kept = object : LruCache<String, ImageBitmap>(KEPT_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.asAndroidBitmap().allocationByteCount
    }

    /** What is there without waiting. */
    fun find(file: OutputEntity): ImageBitmap? = kept[file.uri]

    /** Null when the file has no picture, such as a sound. */
    suspend fun load(file: OutputEntity): ImageBitmap? {
        if (file.missing || file.kind !in withPicture) return null
        find(file)?.let { return it }
        return withContext(workers) {
            suspendCancellableCoroutine { waiting ->
                val signal = CancellationSignal()
                waiting.invokeOnCancellation { signal.cancel() }
                waiting.resume(read(file.uri.toUri(), signal))
            }
        }?.also { kept.put(file.uri, it) }
    }

    private fun read(file: Uri, signal: CancellationSignal): ImageBitmap? = try {
        val picture = resolver.loadThumbnail(file, Size(EDGE, EDGE), signal)
        // Handed to the graphics here, because the first drawing would otherwise do it and hold up the scrolling.
        (picture.copy(Bitmap.Config.HARDWARE, false) ?: picture).asImageBitmap()
    } catch (_: IOException) {
        null
    } catch (_: RuntimeException) {
        // The storage app behind the address can fail in any way it likes.
        null
    }

    private companion object {
        const val AT_ONCE = 3
        val withPicture = setOf(MediaKind.Image, MediaKind.Video)
        const val EDGE = 384
        const val KEPT_BYTES = 32 * 1024 * 1024
    }
}
