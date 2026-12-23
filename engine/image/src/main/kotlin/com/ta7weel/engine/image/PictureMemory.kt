package com.ta7weel.engine.image

import android.app.ActivityManager
import android.content.Context
import android.os.Process
import android.util.Size
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.ErrorCode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Shares out memory between pictures that are converted at the same time.
 *
 * A photo of 48 megapixels takes 192 MB while it is open. Two small ones run side by side, and a large one waits
 * until it has the room for itself. One that would not even fit alone is refused before Android stops the app.
 */
internal class PictureMemory(private val limit: Long) {
    private val free = MutableStateFlow(limit)

    /** Held while waiting, so that a large picture is not overtaken by small ones for ever. */
    private val turn = Mutex()

    suspend fun <T> hold(bytes: Long, block: suspend () -> T): T {
        if (bytes > limit) throw FileProblem(ErrorCode.TooLarge, "Needs $bytes bytes of memory, $limit allowed")
        turn.withLock {
            free.first { it >= bytes }
            free.update { it - bytes }
        }
        try {
            return block()
        } finally {
            free.update { it + bytes }
        }
    }

    companion object {
        private const val BYTES_PER_PIXEL = 4

        /** A phone with 2 GB can then convert 48 megapixels, and one with 4 GB can convert 200. */
        private const val SHARE_OF_PHONE = 4

        /** Android 17 stops an app in the background at 1 GiB on a phone with 4 GB. */
        private const val MOST = 850_000_000L
        private const val MOST_32_BIT = 400_000_000L

        fun limitOf(context: Context): Long {
            val phone = ActivityManager.MemoryInfo()
            context.getSystemService(ActivityManager::class.java).getMemoryInfo(phone)
            return minOf(phone.totalMem / SHARE_OF_PHONE, if (Process.is64Bit()) MOST else MOST_32_BIT)
        }

        /** The most that is open at any moment: while reading, while turning, or while writing. */
        fun needed(
            original: Size,
            target: Size,
            turnedByCamera: Boolean,
            turned: Boolean,
            mayShrink: Boolean,
            writerBytesPerPixel: Double
        ): Long {
            // Android skips pixels in whole steps while it reads. It scales the rest, and turns, into a second picture.
            val step = minOf(original.width / target.width, original.height / target.height).coerceAtLeast(1)
            val read = original.pixels / (step * step)
            val second = if (original == target && !mayShrink && !turnedByCamera) 0 else target.pixels
            return maxOf(
                (read + second) * BYTES_PER_PIXEL,
                if (turned) target.pixels * BYTES_PER_PIXEL * 2 else 0,
                (target.pixels * (BYTES_PER_PIXEL + writerBytesPerPixel)).toLong()
            )
        }

        private val Size.pixels get() = width.toLong() * height
    }
}
