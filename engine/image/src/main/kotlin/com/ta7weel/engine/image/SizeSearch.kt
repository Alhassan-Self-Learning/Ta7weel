package com.ta7weel.engine.image

import android.util.Size
import kotlin.math.sqrt

/** Finds the best picture that fits into [maxBytes]: first with less quality, and then with fewer pixels. */
internal class SizeSearch(private val maxBytes: Long) {
    /** How large the last try was that did not fit, if it had been made with [SHRUNK_QUALITY]. */
    private var tooLarge = 0.0

    fun fits(bytes: Long): Boolean {
        if (bytes > maxBytes) tooLarge = bytes.toDouble()
        return bytes <= maxBytes
    }

    /**
     * Tries at most [MAX_TRIES] of [qualities]. [write] returns the size, and [keep] is called after each try that
     * fits and is better than the one before. Returns false when nothing fits.
     *
     * A format without quality has only one to try.
     */
    suspend fun findQuality(qualities: IntRange, write: suspend (Int) -> Long, keep: () -> Unit): Boolean {
        var low = qualities.first
        var high = qualities.last
        var found = false
        var tries = 0
        while (low <= high && tries++ < MAX_TRIES) {
            val quality = (low + high + 1) / 2
            val bytes = write(quality)
            if (fits(bytes)) {
                keep()
                found = true
                // More tries would not make a difference that anyone can see.
                if (bytes >= maxBytes * CLOSE_ENOUGH) return true
                low = quality + 1
            } else {
                high = quality - 1
            }
        }
        if (!found && qualities.first < SHRUNK_QUALITY) tooLarge *= GROWS_WITH_QUALITY
        return found
    }

    /** The next size to try after [size] did not fit. */
    fun shrink(size: Size): Size {
        check(size.width > 1 || size.height > 1) { "$maxBytes bytes are not enough for a single pixel" }
        val factor = sqrt(maxBytes / tooLarge) * SAFETY
        return size.scaledBy(factor.coerceIn(SMALLEST_STEP, LARGEST_STEP))
    }

    companion object {
        const val MAX_TRIES = 7

        /** A smaller picture in fair quality looks better than a larger one in the lowest. */
        const val SHRUNK_QUALITY = 75
        private const val CLOSE_ENOUGH = 0.95
        private const val GROWS_WITH_QUALITY = 1.7
        private const val SAFETY = 0.95
        private const val SMALLEST_STEP = 0.1
        private const val LARGEST_STEP = 0.9
    }
}
