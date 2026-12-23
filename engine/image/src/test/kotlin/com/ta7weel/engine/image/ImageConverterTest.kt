package com.ta7weel.engine.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Size
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.ConvertRequest
import com.ta7weel.engine.api.EngineEvent
import com.ta7weel.engine.api.InputRef
import com.ta7weel.engine.api.MediaInfo
import com.ta7weel.engine.api.Quality
import com.ta7weel.engine.api.Turn
import com.ta7weel.testing.PictureDifference
import com.ta7weel.testing.PictureSamples
import com.ta7weel.testing.assertLooksLike
import java.io.File
import kotlinx.coroutines.flow.single
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The formats that need no codec of the phone. HEIC and AVIF are tested on the emulators. */
@RunWith(RobolectricTestRunner::class)
class ImageConverterTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val samples = PictureSamples(context)
    private val reference = samples.reference()
    private lateinit var output: File
    private var memoryLimit = 100_000_000L
    private val reader = PictureReader(context.contentResolver)
    private val converter by lazy {
        ImageConverter(reader, pictureWriters(), PictureMemory(memoryLimit), PhoneCheck(reader, folder.root))
    }

    @Before
    fun prepare() {
        output = File(folder.newFolder("job"), "result")
    }

    private fun convert(
        sample: String,
        target: FileFormat,
        options: ConversionOptions = ConversionOptions()
    ): EngineEvent = convert(samples.copyTo(folder.root, sample), target, options)

    private fun convert(input: File, target: FileFormat, options: ConversionOptions): EngineEvent = runBlocking {
        output.delete()
        converter.convert(
            ConvertRequest(InputRef(Uri.fromFile(input), FileFormat.Jpeg), target, options, output)
        ).single()
    }

    private fun result(): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(output)) { decoder, _, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }

    private fun assertResult(event: EngineEvent, width: Int, height: Int, what: String) {
        assertEquals(what, EngineEvent.Output(width, height), event)
        val picture = result()
        assertEquals(what, Size(width, height), Size(picture.width, picture.height))
        assertEquals("$what left something behind", listOf("result"), output.parentFile!!.list()!!.toList())
    }

    @Test
    fun `every kind of picture becomes every simple format and looks the same`() {
        val inputs = listOf("photo.jpg", "photo.png", "photo.webp", "photo.gif", "progressive.jpg", "wrong-name.jpg")
        for (input in inputs) {
            for (target in simple) {
                val what = "$input to $target"
                assertResult(convert(input, target), PictureSamples.WIDTH, PictureSamples.HEIGHT, what)
                val likeness = if (input == "photo.gif") 0.8 else 0.95
                assertLooksLike(reference, result(), what, likeness)
                assertEquals(what, target.mimeType, reader.header(Uri.fromFile(output)).mimeType)
            }
        }
        for (target in simple) {
            assertResult(convert("photo.bmp", target), 320, 240, "BMP to $target")
            assertLooksLike(reference, result(), "BMP to $target")
        }
    }

    @Test
    fun `a photo is upright whatever way the camera was held`() {
        for (orientation in 2..8) {
            val what = "Orientation $orientation"
            val event = convert("turned-$orientation.jpg", FileFormat.Jpeg, ConversionOptions(keepDetails = true))
            assertResult(event, 320, 240, what)
            assertLooksLike(reference, result(), what)
            // Viewers would turn it a second time.
            val left = ExifInterface(output).getAttributeInt(ExifInterface.TAG_ORIENTATION, 0)
            assertTrue(what, left == ExifInterface.ORIENTATION_UNDEFINED || left == ExifInterface.ORIENTATION_NORMAL)
        }
    }

    @Test
    fun `a turned photo is noticed before it takes the memory`() {
        assertTrue(reader.isTurned(Uri.fromFile(samples.copyTo(folder.root, "turned-6.jpg"))))
        listOf("details.jpg", "photo.jpg", "photo.gif", "photo.bmp").forEach {
            assertFalse(it, reader.isTurned(Uri.fromFile(samples.copyTo(folder.root, it))))
        }
    }

    @Test
    fun `turning goes on top of how the camera was held`() {
        val turns = mapOf(Turn.Right to Size(240, 320), Turn.Half to Size(320, 240), Turn.Left to Size(240, 320))
        for ((turn, size) in turns) {
            assertResult(
                convert("turned-6.jpg", FileFormat.Png, ConversionOptions(turn = turn)),
                size.width,
                size.height,
                "$turn"
            )
            val picture = result()
            // The yellow disc is at the top left of the picture.
            val (x, y) = when (turn) {
                Turn.Right -> 240 - 60 to 65
                Turn.Half -> 320 - 65 to 240 - 60
                else -> 60 to 320 - 65
            }
            assertTrue("$turn", Color.red(picture.getPixel(x, y)) > 200 && Color.blue(picture.getPixel(x, y)) < 110)
        }
    }

    @Test
    fun `gray and print colours are read`() {
        assertResult(convert("gray.jpg", FileFormat.Png), 640, 480, "Gray")
        val gray = result().getPixel(130, 120)
        assertEquals(Color.red(gray).toDouble(), Color.blue(gray).toDouble(), 2.0)
        assertResult(convert("cmyk.jpg", FileFormat.Jpeg), 320, 240, "CMYK")
        assertTrue(PictureDifference.between(reference, result()).likeness > 0.9)
    }

    @Test
    fun `what was transparent becomes white where the format has no transparency`() {
        for (input in listOf("see-through.png", "see-through.webp", "see-through-palette.png")) {
            assertResult(convert(input, FileFormat.Jpeg), 320, 240, input)
            assertColor(input, Color.WHITE, result().getPixel(10, 10))
            assertColor(input, Color.rgb(200, 40, 40), result().getPixel(100, 120))
        }
        convert("see-through.png", FileFormat.Jpeg)
        assertColor("Half transparent", Color.rgb(147, 147, 227), result().getPixel(220, 120))
    }

    @Test
    fun `transparency stays where the format has it`() {
        for (target in listOf(FileFormat.Png, FileFormat.WebP)) {
            assertResult(convert("see-through.png", target), 320, 240, "$target")
            val picture = result()
            assertEquals("$target", 0, Color.alpha(picture.getPixel(10, 10)))
            assertEquals("$target", 128.0, Color.alpha(picture.getPixel(220, 120)).toDouble(), 3.0)
        }
    }

    @Test
    fun `the strong colours of new phones stay`() {
        for (target in simple) {
            convert("wide-color.jpg", target)
            val picture = result()
            assertEquals("$target", ColorSpace.get(ColorSpace.Named.DISPLAY_P3), picture.colorSpace)
            assertColor("$target", Color.RED, picture.getPixel(100, 100))
        }
    }

    @Test
    fun `of a moving picture the first one is taken`() {
        for (input in listOf("moving.gif", "moving.webp")) {
            assertResult(convert(input, FileFormat.Jpeg), 160, 120, input)
            assertColor(input, Color.rgb(200, 60, 50), result().getPixel(140, 20))
        }
    }

    @Test
    fun `a look at the file tells its size and whether it moves`() = runTest {
        suspend fun probe(name: String) =
            converter.probe(InputRef(Uri.fromFile(samples.copyTo(folder.root, name)), FileFormat.Jpeg))
        assertEquals(MediaInfo(640, 480), probe("photo.gif"))
        assertEquals(MediaInfo(160, 120, moving = true), probe("moving.gif"))
        assertEquals(MediaInfo(160, 120, moving = true), probe("moving.webp"))
        assertNull(probe("not-a-picture.jpg"))
    }

    @Test
    fun `a damaged file is one clear error and leaves nothing behind`() {
        for (input in listOf("cut-off.jpg", "not-a-picture.jpg", "empty.jpg")) {
            val event = convert(input, FileFormat.Png)
            assertEquals(input, ErrorCode.DamagedFile, (event as EngineEvent.Failed).code)
            assertEquals(input, emptyList<String>(), output.parentFile!!.list()!!.toList())
        }
    }

    @Test
    fun `a file that is gone is an error of its own`() {
        val event = convert(File(folder.root, "nowhere.jpg"), FileFormat.Png, ConversionOptions())
        assertEquals(ErrorCode.InputUnreadable, (event as EngineEvent.Failed).code)
        assertFalse(event.message, event.message.contains("nowhere"))
    }

    @Test
    fun `less quality is a smaller file`() {
        for (target in listOf(FileFormat.Jpeg, FileFormat.WebP)) {
            val sizes = listOf(Quality.High, Quality.Balanced, Quality.Small).map {
                convert("photo.jpg", target, ConversionOptions(quality = it))
                assertLooksLike(reference, result(), "$target $it", likeness = 0.9)
                output.length()
            }
            assertEquals("$target", sizes.sortedDescending().distinct(), sizes)
        }
    }

    @Test
    fun `a longest side keeps the shape and never makes a picture larger`() {
        assertResult(convert("photo.jpg", FileFormat.Jpeg, ConversionOptions(longestSide = 200)), 200, 150, "Smaller")
        assertLooksLike(reference, result())
        assertResult(convert("photo.jpg", FileFormat.Jpeg, ConversionOptions(longestSide = 4000)), 640, 480, "Larger")
        val upright = ConversionOptions(longestSide = 200, turn = Turn.Left)
        assertResult(convert("photo.jpg", FileFormat.Jpeg, upright), 150, 200, "Upright")
    }

    @Test
    fun `a largest file size is kept, with less quality first and then with fewer pixels`() {
        for (target in simple) {
            for (limit in listOf(100_000L, 20_000L, 10_000L)) {
                val what = "$target in $limit"
                val options = ConversionOptions(maxBytes = limit, keepDetails = true, keepLocation = true)
                val event = convert("details.jpg", target, options)
                assertTrue("$what: $event", event is EngineEvent.Output)
                assertTrue("$what: ${output.length()}", output.length() <= limit)
                assertTrue(
                    "$what wastes room: ${output.length()}",
                    target != FileFormat.Jpeg || output.length() > limit / 4
                )
                assertLooksLike(reference, result(), what, likeness = 0.8)
                assertNotNull(what, ExifInterface(output).latLong)
            }
        }
    }

    @Test
    fun `the place is gone unless it was asked for`() {
        for (input in listOf("details.jpg", "details.png", "details.webp")) {
            for (target in simple) {
                val what = "$input to $target"
                convert(input, target)
                assertNull(what, ExifInterface(output).latLong)
                assertNull(what, ExifInterface(output).getAttribute(ExifInterface.TAG_MODEL))
                assertNoSecrets(what)

                convert(input, target, ConversionOptions(keepLocation = true))
                val place = ExifInterface(output).latLong
                assertArrayEquals(what, doubleArrayOf(PictureSamples.LATITUDE, PictureSamples.LONGITUDE), place, 0.001)
                assertNull(what, ExifInterface(output).getAttribute(ExifInterface.TAG_MODEL))
                assertNoSecrets(what)
            }
        }
    }

    @Test
    fun `date and camera stay when asked, without the place`() {
        for (target in simple) {
            convert("details.jpg", target, ConversionOptions(keepDetails = true))
            val details = ExifInterface(output)
            assertEquals("$target", PictureSamples.DATE, details.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
            assertEquals("$target", "+04:00", details.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL))
            assertEquals("$target", PictureSamples.CAMERA, details.getAttribute(ExifInterface.TAG_MODEL))
            assertNull("$target", details.latLong)
            assertNoSecrets("$target")
        }
    }

    private fun assertNoSecrets(what: String) {
        val content = output.readBytes().toString(Charsets.ISO_8859_1)
        PictureSamples.SECRETS.forEach { assertFalse("$what holds $it", content.contains(it)) }
        val details = ExifInterface(output)
        assertNull(what, details.getAttribute(ExifInterface.TAG_ARTIST))
        assertNull(what, details.getAttribute(ExifInterface.TAG_XMP))
    }

    @Test
    fun `a picture that needs more memory than allowed is refused before it is loaded`() {
        memoryLimit = 1_000_000
        val event = convert("photo.jpg", FileFormat.Jpeg)
        assertEquals(ErrorCode.TooLarge, (event as EngineEvent.Failed).code)
        // A smaller result needs less, so this is the way out that the message can offer.
        assertResult(convert("photo.jpg", FileFormat.Jpeg, ConversionOptions(longestSide = 160)), 160, 120, "Smaller")
    }

    private fun assertColor(what: String, expected: Int, actual: Int) {
        for (channel in listOf<(Int) -> Int>(Color::red, Color::green, Color::blue)) {
            assertEquals(
                "$what ${Integer.toHexString(actual)}",
                channel(expected).toDouble(),
                channel(actual).toDouble(),
                6.0
            )
        }
    }

    private companion object {
        val simple = listOf(FileFormat.Jpeg, FileFormat.Png, FileFormat.WebP)
    }
}
