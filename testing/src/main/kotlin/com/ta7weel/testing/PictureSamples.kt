package com.ta7weel.testing

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

/** The pictures made by `testing/samples/make_samples.py`. [context] is the one of the tests, not of the app. */
class PictureSamples(private val context: Context) {
    /** What every sample that is called "photo", "turned" or "details" shows. */
    fun reference(): Bitmap = context.assets.open("$FOLDER/photo.jpg").use(BitmapFactory::decodeStream)

    fun bytes(name: String): ByteArray = context.assets.open("$FOLDER/$name").use { it.readBytes() }

    fun copyTo(folder: File, name: String): File = File(folder, name).apply { writeBytes(bytes(name)) }

    companion object {
        private const val FOLDER = "samples"
        const val WIDTH = 640
        const val HEIGHT = 480
        const val LATITUDE = 15.5
        const val LONGITUDE = 65.25
        const val CAMERA = "Sample camera"
        const val DATE = "2026:07:15 18:30:45"

        /** Written into the samples with details. A result must never hold any of these. */
        val SECRETS = listOf("SERIAL-0001", "Sample owner", "maker note with a place", "GPSLatitude=")
    }
}

/** How far apart two pictures are for someone who looks at them. */
class PictureDifference(
    /** 1 when the shapes are the same, about 0 when they have nothing in common. */
    val likeness: Double,
    /** Of 255, for the colour channel that is furthest off on average. */
    val color: Double
) {
    override fun toString() =
        "likeness ${(likeness * 1000).roundToInt() / 1000.0}, colours off by ${color.roundToInt()}"

    companion object {
        private const val WIDTH = 160
        private const val WINDOW = 8

        /** Nobody sees a smaller difference without both pictures side by side. */
        const val MOST_COLOR = 6

        // Keep the division stable where a part of the picture has one colour.
        private const val SMALL_MEAN = 6.5
        private const val SMALL_VARIANCE = 58.5

        /** Both are made smaller first, so that the noise of an encoder does not count. */
        fun between(one: Bitmap, other: Bitmap): PictureDifference {
            val shape = one.width.toDouble() / one.height
            val otherShape = other.width.toDouble() / other.height
            require(abs(shape - otherShape) < 0.02 * shape) {
                "One picture is ${one.width} x ${one.height}, the other ${other.width} x ${other.height}"
            }
            val height = (WIDTH / shape).roundToInt()
            val first = one.pixels(height)
            val second = other.pixels(height)
            val color = listOf(16, 8, 0).maxOf { shift ->
                first.indices.sumOf { abs((first[it] shr shift and 0xFF) - (second[it] shr shift and 0xFF)) }
                    .toDouble() / first.size
            }
            return PictureDifference(likeness(first, second, height), color)
        }

        private fun Bitmap.pixels(height: Int): IntArray {
            var picture = copy(Bitmap.Config.ARGB_8888, false)
            // Halving first counts every pixel. One large step would skip most of them.
            while (picture.width >= WIDTH * 2) {
                picture = Bitmap.createScaledBitmap(picture, picture.width / 2, picture.height / 2, true)
            }
            val small = Bitmap.createBitmap(WIDTH, height, Bitmap.Config.ARGB_8888)
            Canvas(small).drawBitmap(
                picture,
                null,
                android.graphics.Rect(0, 0, WIDTH, height),
                Paint(Paint.FILTER_BITMAP_FLAG)
            )
            return IntArray(WIDTH * height).also { small.getPixels(it, 0, WIDTH, 0, 0, WIDTH, height) }
        }

        /** The mean of the "structural similarity" of all windows, by Wang and others, 2004. */
        private fun likeness(one: IntArray, other: IntArray, height: Int): Double {
            var sum = 0.0
            var windows = 0
            for (top in 0..height - WINDOW step WINDOW / 2) {
                for (left in 0..WIDTH - WINDOW step WINDOW / 2) {
                    sum += likeness(one, other, left, top)
                    windows++
                }
            }
            return sum / windows
        }

        private fun likeness(one: IntArray, other: IntArray, left: Int, top: Int): Double {
            var a = 0.0
            var b = 0.0
            var aa = 0.0
            var bb = 0.0
            var ab = 0.0
            for (y in top until top + WINDOW) {
                for (x in left until left + WINDOW) {
                    val first = brightness(one[y * WIDTH + x])
                    val second = brightness(other[y * WIDTH + x])
                    a += first
                    b += second
                    aa += first * first
                    bb += second * second
                    ab += first * second
                }
            }
            val count = WINDOW * WINDOW
            a /= count
            b /= count
            return (2 * a * b + SMALL_MEAN) * (2 * (ab / count - a * b) + SMALL_VARIANCE) /
                ((a * a + b * b + SMALL_MEAN) * (aa / count - a * a + bb / count - b * b + SMALL_VARIANCE))
        }

        private fun brightness(pixel: Int) =
            0.299 * (pixel shr 16 and 0xFF) + 0.587 * (pixel shr 8 and 0xFF) + 0.114 * (pixel and 0xFF)
    }
}

/** Fails when someone would notice that [actual] is not the same picture as [expected]. */
fun assertLooksLike(
    expected: Bitmap,
    actual: Bitmap,
    what: String = "Picture",
    likeness: Double = 0.95,
    color: Int = PictureDifference.MOST_COLOR
) {
    val difference = PictureDifference.between(expected, actual)
    if (difference.likeness < likeness || difference.color > color) {
        throw AssertionError("$what looks different: $difference")
    }
}
