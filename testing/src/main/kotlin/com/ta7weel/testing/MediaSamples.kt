package com.ta7weel.testing

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

/** The videos and sounds made by `testing/samples/make_media_samples.py`. All of them last three seconds. */
class MediaSamples(private val context: Context) {
    fun copyTo(folder: File, name: String): File = File(folder, name).apply {
        context.assets.open("samples/$name").use { input -> outputStream().use(input::copyTo) }
    }

    companion object {
        const val DURATION_MS = 3000L

        /** The four corners from the top left: right and then down. */
        val colors = listOf(
            Color.rgb(200, 60, 50),
            Color.rgb(60, 170, 80),
            Color.rgb(50, 80, 190),
            Color.rgb(230, 230, 220)
        )

        /** The colours a frame shows in its corners, from the top left: right and then down. */
        fun corners(frame: Bitmap): List<Int> = colors.indices.map { index ->
            frame.getPixel(
                frame.width / 4 + index % 2 * frame.width / 2,
                frame.height / 5 + index / 2 * frame.height * 3 / 5
            )
        }

        /** Fails when a video is turned or mirrored, or when its colours are off by more than [tolerance]. */
        fun assertRightColors(found: List<Int>, what: String, tolerance: Int, colors: List<Int> = this.colors) {
            val furthest = colors.indices.maxOf { index ->
                listOf<(Int) -> Int>(Color::red, Color::green, Color::blue)
                    .maxOf { abs(it(found[index]) - it(colors[index])) }
            }
            if (furthest > tolerance) {
                val seen = found.map { Triple(Color.red(it), Color.green(it), Color.blue(it)) }
                throw AssertionError("$what has the colours $seen, off by $furthest")
            }
        }

        /** The moment of the original video that a frame shows, read from the white bar in its middle. */
        fun timeOf(frame: Bitmap): Long {
            val white = (0 until frame.width).count { Color.green(frame.getPixel(it, frame.height / 2)) > 127 }
            return (white * DURATION_MS / frame.width.toDouble()).roundToInt().toLong()
        }
    }
}
