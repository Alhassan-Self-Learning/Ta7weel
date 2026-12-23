package com.ta7weel.feature.intake

import android.graphics.ImageDecoder
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.ta7weel.core.network.WebClient
import com.ta7weel.core.network.WebProblem
import com.ta7weel.source.api.Link
import java.io.IOException
import java.nio.ByteBuffer
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Request

/** The small pictures of a post. One that is missing, too large or broken is left out without a word. */
internal class Previews(private val web: WebClient) {
    private val slots = Semaphore(PARALLEL)
    private val known = LruCache<String, ImageBitmap>(KEPT)

    suspend fun load(link: Link): ImageBitmap? = known[link.address] ?: slots.withPermit {
        try {
            web.open(Request.Builder().url(link.address).build(), allowHttp = false) { response ->
                val source = response.body.source()
                val isUsable = response.isSuccessful && !source.request(MAX_BYTES + 1)
                if (isUsable) decodePreview(source.readByteArray()) else null
            }
        } catch (_: WebProblem) {
            null
        } catch (_: IOException) {
            null
        }
    }?.also { known.put(link.address, it) }

    private companion object {
        const val PARALLEL = 4
        const val KEPT = 60
        const val MAX_BYTES = 4L * 1024 * 1024
    }
}

private const val MAX_PIXELS = 50_000_000L

/** 56 dp on the sharpest screens. */
private const val WANTED_PIXELS = 200

/** Reads only as many pixels as a small picture needs. Whatever is wrong with it is an [IOException]. */
internal fun decodePreview(bytes: ByteArray): ImageBitmap =
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
        val size = info.size
        if (size.width.toLong() * size.height > MAX_PIXELS) throw IOException("Too many pixels for a preview")
        decoder.setTargetSampleSize((minOf(size.width, size.height) / WANTED_PIXELS).coerceAtLeast(1))
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }.asImageBitmap()
