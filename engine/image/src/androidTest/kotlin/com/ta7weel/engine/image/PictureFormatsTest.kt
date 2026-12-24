package com.ta7weel.engine.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.media.MediaCodecList
import android.net.Uri
import android.os.Build
import android.util.Log
import android.util.Size
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.ConvertRequest
import com.ta7weel.engine.api.EngineEvent
import com.ta7weel.engine.api.InputRef
import com.ta7weel.engine.api.Quality
import com.ta7weel.engine.api.Turn
import com.ta7weel.testing.PictureDifference
import com.ta7weel.testing.PictureSamples
import com.ta7weel.testing.assertLooksLike
import java.io.File
import java.io.IOException
import kotlin.math.abs
import kotlinx.coroutines.flow.single
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Every format with the codecs of a real Android. HEIC and AVIF exist only here. */
@RunWith(AndroidJUnit4::class)
class PictureFormatsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val samples = PictureSamples(InstrumentationRegistry.getInstrumentation().context)
    private val reference = samples.reference()
    private val converter = ImageConverter.create(context)
    private val folder = File(context.cacheDir, "formats")
    private val output = File(folder, "job/result")

    @Before
    fun prepare() {
        assertTrue(File(folder, "job").mkdirs())
    }

    @After
    fun cleanUp() {
        folder.deleteRecursively()
    }

    private fun convert(sample: String, target: FileFormat, options: ConversionOptions = ConversionOptions()) =
        convert(samples.copyTo(folder, sample), target, options)

    private fun convert(input: File, target: FileFormat, options: ConversionOptions): EngineEvent = runBlocking {
        output.delete()
        val source = formatOf(input.name)
        converter.convert(ConvertRequest(InputRef(Uri.fromFile(input), source), target, options, output)).single()
    }

    private fun formatOf(name: String) = checkNotNull(FileFormat.fromName(name))

    /**
     * Until Android 13, Android takes the full range of brightness in a HEIC or AVIF file for the smaller range of
     * video, so every app gets a little too much contrast from it. For the samples that makes 7 to 8.6. Android 14 does
     * not do it. So this allows what Android does alone, and a little for the new file.
     */
    private fun mostColor(source: FileFormat) = if (source in listOf(FileFormat.Heic, FileFormat.Avif) &&
        Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE
    ) {
        val alone = PictureDifference.between(
            reference,
            result(samples.copyTo(folder, "photo.${source.extension}"))
        )
        (alone.color.toInt() + 2).coerceIn(PictureDifference.MOST_COLOR, 9)
    } else {
        PictureDifference.MOST_COLOR
    }

    private fun result(file: File = output): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, _, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }

    private val offered by lazy { runBlocking { converter.capabilities() } }
    private val targets get() = offered.map { it.target }
    private val sources get() = offered.first().sources

    /** Android's own list, so that a check that is too strict fails here and does not just offer less. */
    private fun hasEncoder(type: String) = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
        .any { it.isEncoder && type in it.supportedTypes }

    /** What Android says about itself is one thing. Android 13 can say that it opens AVIF only with some decoders. */
    private fun androidOpens(sample: String) = try {
        result(samples.copyTo(folder, sample)).width > 0
    } catch (_: IOException) {
        false
    }

    @Test
    fun onlyWhatThePhoneCanDoIsOffered() {
        val started = System.nanoTime()
        val formats = targets
        val millis = (System.nanoTime() - started) / 1_000_000
        Log.i("Ta7weelTiming", "Android ${Build.VERSION.SDK_INT}: $formats from $sources, checked in $millis ms")
        assertTrue("$targets", targets.containsAll(listOf(FileFormat.Jpeg, FileFormat.Png, FileFormat.WebP)))
        assertEquals("HEIC", hasEncoder("video/hevc"), FileFormat.Heic in targets)
        val canPack = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        assertEquals("AVIF", hasEncoder("video/av01") && canPack, FileFormat.Avif in targets)
        assertTrue("$sources", FileFormat.Heic in sources)
        assertEquals("$sources", androidOpens("photo.avif"), FileFormat.Avif in sources)
    }

    @Test
    fun everyInputBecomesEveryOutput() {
        val problems = mutableListOf<String>()
        for (source in sources) {
            for (target in targets) {
                val what = "$source to $target"
                val event = convert("photo.${source.extension}", target)
                val size = when (source) {
                    FileFormat.Bmp -> Size(320, 240)

                    // A drawing has no pixels, so it gets a size that is good to use.
                    FileFormat.Svg -> Size(1024, 768)

                    else -> Size(640, 480)
                }
                if (event != EngineEvent.Output(size.width, size.height)) {
                    problems += "$what: $event"
                    continue
                }
                val difference = PictureDifference.between(reference, result())
                Log.i("Ta7weelTiming", "$what: ${output.length()} bytes, $difference")
                // GIF has only 256 colours.
                val likeness = if (source == FileFormat.Gif) 0.8 else 0.93
                if (difference.likeness < likeness ||
                    difference.color > mostColor(source)
                ) {
                    problems += "$what: $difference"
                }
            }
        }
        assertEquals(problems.joinToString("\n"), 0, problems.size)
    }

    @Test
    fun picturesOfAwkwardSizesKeepTheirEdges() {
        val sizes = listOf(Size(1, 1), Size(17, 33), Size(200, 101), Size(512, 512), Size(513, 1), Size(1025, 700))
        for (size in sizes) {
            val picture = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
            picture.eraseColor(Color.rgb(180, 90, 60))
            val input = File(folder, "size.png")
            input.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
            for (target in targets) {
                val what = "$size to $target"
                val event = convert(input, target, ConversionOptions())
                assertEquals(what, EngineEvent.Output(size.width, size.height), event)
                val last = result().getPixel(size.width - 1, size.height - 1)
                val off = listOf(Color.red(last) - 180, Color.green(last) - 90, Color.blue(last) - 60).maxOf(::abs)
                assertTrue("$what ends in ${Integer.toHexString(last)}", off <= 12)
            }
        }
    }

    @Test
    fun thePlaceIsGoneUnlessItWasAskedFor() {
        for (input in listOf("details.jpg", "details.heic")) {
            for (target in targets) {
                val what = "$input to $target"
                assertTrue(what, convert(input, target) is EngineEvent.Output)
                assertNoSecrets(what)
                val none = details(target)
                assertNull(what, none?.latLong)
                assertNull(what, none?.getAttribute(ExifInterface.TAG_MODEL))
                assertFalse(what, output.readBytes().toString(Charsets.ISO_8859_1).contains(PictureSamples.CAMERA))

                val event = convert(input, target, ConversionOptions(keepLocation = true, keepDetails = true))
                assertTrue("$what: $event", event is EngineEvent.Output)
                assertNoSecrets(what)
                assertLooksLike(reference, result(), what, likeness = 0.9, color = mostColor(formatOf(input)))
                if (!canReadDetails(target)) continue
                val all = checkNotNull(details(target))
                val place = checkNotNull(all.latLong) { "$what lost the place" }
                assertEquals(what, PictureSamples.LATITUDE, place[0], 0.001)
                assertEquals(what, PictureSamples.LONGITUDE, place[1], 0.001)
                assertEquals(what, PictureSamples.CAMERA, all.getAttribute(ExifInterface.TAG_MODEL))
                assertEquals(what, PictureSamples.DATE, all.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
            }
        }
    }

    private fun canReadDetails(format: FileFormat) =
        format != FileFormat.Avif || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    private fun details(format: FileFormat) = if (canReadDetails(format)) ExifInterface(output) else null

    private fun assertNoSecrets(what: String) {
        val content = output.readBytes().toString(Charsets.ISO_8859_1)
        PictureSamples.SECRETS.forEach { assertFalse("$what holds $it", content.contains(it)) }
    }

    @Test
    fun aPhotoFromAnUprightPhoneIsUpright() {
        for (input in listOf("turned-6.jpg", "turned.heic")) {
            for (target in targets) {
                assertEquals("$input to $target", EngineEvent.Output(320, 240), convert(input, target))
                val color = mostColor(formatOf(input))
                assertLooksLike(reference, result(), "$input to $target", likeness = 0.9, color = color)
            }
            assertEquals(
                EngineEvent.Output(240, 320),
                convert(input, FileFormat.Jpeg, ConversionOptions(turn = Turn.Right))
            )
        }
    }

    @Test
    fun qualityAndFileSizeAreKept() {
        for (target in targets - FileFormat.Png) {
            val sizes = listOf(Quality.High, Quality.Balanced, Quality.Small).map {
                val event = convert("photo.png", target, ConversionOptions(quality = it))
                assertTrue("$target $it: $event", event is EngineEvent.Output)
                output.length()
            }
            Log.i("Ta7weelTiming", "$target in three qualities: $sizes bytes")
            assertTrue("$target: $sizes", sizes[0] > sizes[1] && sizes[1] > sizes[2])
        }
        for (target in targets) {
            val event = convert("photo.png", target, ConversionOptions(maxBytes = 15_000, keepLocation = true))
            assertTrue("$target: $event", event is EngineEvent.Output)
            assertTrue("$target: ${output.length()}", output.length() <= 15_000)
            assertLooksLike(reference, result(), "$target in 15 kB", likeness = 0.75)
        }
    }

    @Test
    fun transparencyIsKeptOrBecomesWhite() {
        for (target in targets) {
            convert("see-through.png", target)
            val corner = result().getPixel(10, 10)
            if (target == FileFormat.Png || target == FileFormat.WebP) {
                assertEquals("$target", 0, Color.alpha(corner))
            } else {
                assertTrue("$target: ${Integer.toHexString(corner)}", Color.green(corner) > 245)
            }
        }
    }

    @Test
    fun damagedFilesAreOneClearError() {
        for (input in listOf("cut-off.jpg", "empty.jpg", "not-a-picture.jpg")) {
            for (target in targets) {
                val event = convert(input, target)
                assertEquals("$input to $target", ErrorCode.DamagedFile, (event as? EngineEvent.Failed)?.code)
                assertEquals("$input to $target", 0, File(folder, "job").list()!!.size)
            }
        }
        val heic = File(folder, "cut.heic").apply { writeBytes(samples.bytes("photo.heic").copyOf(8000)) }
        val event = convert(heic, FileFormat.Jpeg, ConversionOptions())
        assertEquals("$event", ErrorCode.DamagedFile, (event as? EngineEvent.Failed)?.code)
    }
}
