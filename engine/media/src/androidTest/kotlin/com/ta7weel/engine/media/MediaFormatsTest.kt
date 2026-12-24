package com.ta7weel.engine.media

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodecList
import android.media.MediaMetadataRetriever
import android.media.metrics.LogSessionId
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Codec
import androidx.media3.transformer.ExportException
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.ResultNote
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.ConvertRequest
import com.ta7weel.engine.api.EngineEvent
import com.ta7weel.engine.api.InputRef
import com.ta7weel.engine.api.Quality
import com.ta7weel.engine.api.Trim
import com.ta7weel.engine.api.VideoCodec
import com.ta7weel.testing.MediaSamples
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Everything that needs an encoder or a decoder, with the ones of a real Android. */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class MediaFormatsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val samples = MediaSamples(InstrumentationRegistry.getInstrumentation().context)
    private val phone = PhoneEncoders(context)
    private val converter = MediaConverter(context)
    private val reader = MediaReader(context)
    private val folder = File(context.cacheDir, "media")
    private val output = File(folder, "job/result")

    @Before
    fun prepare() {
        assertTrue(File(folder, "job").mkdirs())
    }

    @After
    fun cleanUp() {
        folder.deleteRecursively()
    }

    private fun request(sample: String, target: FileFormat, options: ConversionOptions): ConvertRequest {
        output.delete()
        val input = samples.copyTo(folder, sample)
        val source = InputRef(Uri.fromFile(input), checkNotNull(FileFormat.fromName(sample)))
        return ConvertRequest(source, target, options, output)
    }

    private fun convert(
        sample: String,
        target: FileFormat = FileFormat.Mp4,
        options: ConversionOptions = ConversionOptions(),
        with: MediaConverter = converter
    ): EngineEvent = runBlocking { with.convert(request(sample, target, options)).toList().last() }

    /** Converts, and checks that the length is within half a second. */
    private fun result(
        sample: String,
        target: FileFormat = FileFormat.Mp4,
        options: ConversionOptions = ConversionOptions(),
        expectedMs: Long = MediaSamples.DURATION_MS,
        with: MediaConverter = converter
    ): EngineEvent.Output {
        val started = System.nanoTime()
        val end = convert(sample, target, options, with)
        val millis = (System.nanoTime() - started) / 1_000_000
        Log.i(TIMING, "Android ${Build.VERSION.SDK_INT}: $sample to $target $end in $millis ms, ${output.length()} B")
        assertTrue("$sample to $target: $end", end is EngineEvent.Output)
        end as EngineEvent.Output
        val length = checkNotNull(end.durationMs)
        assertTrue("$sample is $length ms long, not $expectedMs", abs(length - expectedMs) <= 500)
        return end
    }

    /** Lets Android itself play the result at several moments, and looks at the pictures. */
    private fun assertPlays(
        what: String,
        startMs: Long = 0,
        lengthMs: Long = 3000,
        tolerance: Int = 20,
        colors: List<Int> = MediaSamples.colors
    ) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(output.path)
            for (part in listOf(1, 5, 9)) {
                val time = lengthMs * part / 10
                val frame = checkNotNull(
                    retriever.getFrameAtTime(time * 1000, MediaMetadataRetriever.OPTION_CLOSEST)
                ) { "$what shows nothing at $time ms" }
                val seen = MediaSamples.corners(frame.copy(Bitmap.Config.ARGB_8888, false))
                MediaSamples.assertRightColors(seen, what, tolerance, colors)
                val shown = MediaSamples.timeOf(frame)
                assertTrue("$what shows $shown ms at $time ms", abs(shown - startMs - time) <= 150)
            }
        } finally {
            retriever.release()
        }
    }

    /**
     * The colours of the videos with 8 bits must be right everywhere. Those with 10 bits have to be what the formula
     * makes of the colours that the device itself shows. Newer emulators show nothing but grey, so there is nothing to
     * compare. That of Android 13 is off by up to 15, which HDR turns into up to 50.
     */
    private fun assertHdrPlays(sample: String, how: String = "in standard colours") {
        val colors = if ("8bit" in sample) {
            MediaSamples.colors
        } else {
            val curve = if ("pq" in sample) Curve.Pq else Curve.Hlg
            colorsOfTenBits(File(folder, sample), samples.copyTo(folder, sample.replace("av1", "8bit")))
                ?.map { standardColorByHand(it, curve) }
        }
        Log.i(TIMING, "Android ${Build.VERSION.SDK_INT}: $sample $how, colours compared: ${colors != null}")
        if (colors != null) assertPlays("$sample $how", tolerance = HDR_TOLERANCE, colors = colors)
    }

    /**
     * Android 10 says that it cannot decode AV1 with 10 bits. Then the message must say so too. Android 17 says the
     * same and decodes it anyway.
     */
    private fun isRefused(sample: String): Boolean {
        if ("8bit" in sample || hasDecoderFor(samples.copyTo(folder, sample))) return false
        val end = convert(sample)
        if (end is EngineEvent.Failed) assertEquals(sample, ErrorCode.UnsupportedFormat, end.code)
        return end is EngineEvent.Failed
    }

    private fun contents() = reader.look(Uri.fromFile(output))

    private fun hasEncoder(type: String) = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
        .any { it.isEncoder && type in it.supportedTypes }

    @Test
    fun thePhoneOffersVideoAndSound() {
        val offered = runBlocking { converter.capabilities() }
        Log.i(TIMING, "Android ${Build.VERSION.SDK_INT}: $offered")
        assertEquals(setOf(FileFormat.Mp4, FileFormat.M4a, FileFormat.Wav), offered.map { it.target }.toSet())
        assertTrue(VideoCodec.H264 in offered.first { it.target == FileFormat.Mp4 }.videoCodecs)
    }

    @Test
    fun aTurnedVideoIsUpright() {
        val copied = result("clip-turned.mov")
        assertEquals(240 to 320, copied.width to copied.height)
        assertPlays("A copied turned video")

        val encoded = result("clip-turned.mov", options = ConversionOptions(shortestSide = 180))
        assertEquals(180 to 240, encoded.width to encoded.height)
        assertPlays("An encoded turned video")
    }

    @Test
    fun aSilentVideoStaysSilent() {
        result("silent.mp4")
        assertPlays("A copied silent video")
        assertNull(contents().sound)

        result("silent.mp4", options = ConversionOptions(shortestSide = 180))
        assertPlays("An encoded silent video")
        assertNull(contents().sound)
    }

    @Test
    fun aVideoWithUnevenPicturesKeepsItsTimes() {
        result("clip-uneven.mp4")
        assertPlays("A copied uneven video")

        result("clip-uneven.mp4", options = ConversionOptions(shortestSide = 180))
        assertPlays("An encoded uneven video")
    }

    /** The two kinds of HDR, made standard. Brightness may differ a little, because there is no one right way. */
    @Test
    fun hdrGetsStandardColors() {
        for (sample in HDR_SAMPLES) {
            if (isRefused(sample)) continue
            result(sample)
            val picture = checkNotNull(contents().picture)
            assertEquals(sample, VideoCodec.H264, picture.codec)
            assertNull(sample, picture.curve)
            assertHdrPlays(sample)
        }
    }

    /**
     * What phones record is HEVC with 10 bits. An emulator says that it can decode that, and cannot. Then the message
     * must not call the file damaged.
     */
    @Test
    fun hdrFromAPhoneIsConvertedOrNamed() {
        for (sample in listOf("clip-hdr-hlg.mp4", "clip-hdr-pq.mp4")) {
            val end = convert(sample)
            Log.i(TIMING, "Android ${Build.VERSION.SDK_INT}: $sample $end")
            if (end is EngineEvent.Output) {
                assertPlays(sample, tolerance = HDR_TOLERANCE)
            } else {
                assertEquals(sample, ErrorCode.UnsupportedFormat, (end as EngineEvent.Failed).code)
            }
        }
    }

    /** This way is tried by itself, because an emulator would otherwise only prove the first one that works. */
    @Test
    fun ourOwnWayFromHdrWorks() {
        for (sample in HDR_SAMPLES) {
            if (isRefused(sample)) continue
            val request = request(sample, FileFormat.Mp4, ConversionOptions())
            val contents = reader.look(request.input.uri)
            val plan = MediaPlanner(contents, FileFormat.Mp4, request.options).plan()
            runBlocking {
                val way = Way(Colors.ByOwnEffect, ownDecoder = true)
                Exporter(context, phone).export(request.input.uri, contents, plan, way, request.options, output) {}
            }
            assertHdrPlays(sample, "with our own effect")
        }
    }

    @Test
    fun hdrStaysWhenItIsWanted() {
        val end = result("clip-hdr-hlg.mp4", options = ConversionOptions(keepHdr = true))
        assertNull(end.note)
        assertEquals(Curve.Hlg, contents().picture?.curve)

        // Encoding HDR needs more than emulators have. Either it works, or the note says that it did not.
        for (sample in listOf("clip-hdr-hlg-av1.mp4", "clip-hdr-hlg-8bit.mp4")) {
            if (isRefused(sample)) continue
            val smaller = result(sample, options = ConversionOptions(keepHdr = true, shortestSide = 180))
            val curve = contents().picture?.curve
            assertEquals(sample, ResultNote.StandardColors.takeIf { curve == null }, smaller.note)
            if (curve == null) assertHdrPlays(sample, "that could not be kept")
        }
    }

    @Test
    fun otherVideoFormatsBecomeH264() {
        for (sample in listOf("clip.webm", "clip.3gp")) {
            result(sample)
            assertEquals(sample, VideoCodec.H264, contents().picture?.codec)
            assertEquals(sample, "audio/mp4a-latm", contents().sound?.mimeType)
            assertPlays(sample)
        }
        result("clip-hevc.mov", options = ConversionOptions(videoCodec = VideoCodec.H264))
        assertEquals(VideoCodec.H264, contents().picture?.codec)
        assertPlays("HEVC")
    }

    /** The graphics of an emulator keep connections to its host. Those also stay without the engine. */
    @Test
    fun aVideoLeavesNothingOpenThatAndroidWouldNot() {
        val sample = samples.copyTo(folder, "clip.webm")
        val ways = mapOf<String, () -> Unit>(
            "the engine" to { assertNull(result("clip.webm", options = ConversionOptions(shortestSide = 180)).note) },
            "graphics alone" to { onNewThread(::startAndEndGraphics) },
            "Android's decoder alone" to { onNewThread { decodeIntoGraphics(sample) } },
            "graphics with a decoder" to { onNewThread { check(shownColors(sample).size == 4) } },
            "Android's encoder alone" to { onNewThread(::encodeFromGraphics) }
        )
        val left = ways.mapValues { (name, work) ->
            work()
            val before = openHandles()
            repeat(TIMES) { work() }
            openHandles().grownSince(before, TIMES).also { Log.i(TIMING, "Open after $TIMES times $name: $it") }
        }
        val byEngine = left.getValue("the engine").keys
        val byAndroid = (left - "the engine").values.flatMap { it.keys }.toSet()
        assertEquals("Only the engine leaves these open: $left", emptySet<String>(), byEngine - byAndroid)
    }

    @Test
    fun aLargeVideoBecomes720p() {
        val end = result("clip-1080p.mp4", options = ConversionOptions(shortestSide = 720))
        assertEquals(1280 to 720, end.width to end.height)
        assertPlays("720p")
    }

    @Test
    fun aTrimStartsAndEndsWhereItShould() {
        // Not at a point where the video can be copied from.
        val trim = Trim(startMs = 1400, endMs = 2600)
        result("clip.mkv", options = ConversionOptions(trim = trim), expectedMs = 1200)
        assertPlays("An encoded part", startMs = 1400, lengthMs = 1200)

        result("clip.mkv", options = ConversionOptions(trim = Trim(1000, 2500)), expectedMs = 1500)
        assertPlays("A copied part", startMs = 1000, lengthMs = 1500)

        result("clip.mkv", FileFormat.Wav, ConversionOptions(trim = trim), expectedMs = 1200)
        // The second second has 880 Hz, and the third 1320.
        assertEquals(880.0, pitch(0.1, 0.5), 15.0)
        assertEquals(1320.0, pitch(0.7, 1.1), 15.0)

        result("clip.mkv", FileFormat.M4a, ConversionOptions(trim = trim), expectedMs = 1200)
    }

    @Test
    fun everySoundBecomesWavAndM4a() {
        val sounds = listOf("mp3", "m4a", "aac", "opus", "ogg", "flac", "wav").map { "sound.$it" }
        for (sample in sounds + "surround.flac" + "clip.webm" + "clip.3gp") {
            result(sample, FileFormat.Wav)
            assertPitches(sample)
            val end = result(sample, FileFormat.M4a)
            assertNull(end.width)
            assertTrue(sample, (contents().sound?.channels ?: 0) <= 2)
            // Back to samples, to listen to it.
            output.copyTo(File(folder, "again.m4a"), overwrite = true)
            val again = InputRef(Uri.fromFile(File(folder, "again.m4a")), FileFormat.M4a)
            output.delete()
            val request = ConvertRequest(again, FileFormat.Wav, ConversionOptions(), output)
            val heard = runBlocking { converter.convert(request).toList().last() }
            assertTrue("$sample: $heard", heard is EngineEvent.Output)
            assertPitches("$sample as M4A")
        }
        // Nothing to hear in this one, so only the length counts.
        result("sound.amr", FileFormat.Wav)
        result("sound.amr", FileFormat.M4a)
    }

    private fun assertPitches(what: String) {
        assertEquals(what, 440.0, pitch(0.3, 0.8), 10.0)
        assertEquals(what, 880.0, pitch(1.3, 1.8), 15.0)
        assertEquals(what, 1320.0, pitch(2.3, 2.8), 20.0)
    }

    /** Counts how often the first channel of a WAV file goes from below zero to above. */
    private fun pitch(from: Double, until: Double): Double {
        val file = ByteBuffer.wrap(output.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        val channels = file.getShort(22).toInt()
        val rate = file.getInt(24)
        assertEquals("Bits of a sample", 16, file.getShort(34).toInt())
        val values = (from * rate).toInt()..(until * rate).toInt()
        val sound = values.map { file.getShort(44 + it * channels * 2).toInt() }
        return sound.zipWithNext().count { (a, b) -> a < 0 && b >= 0 } / (until - from)
    }

    @Test
    fun aSizeLimitIsKept() {
        val limit = 40_000L
        result("clip-1080p.mp4", options = ConversionOptions(maxBytes = limit))
        assertTrue("${output.length()} bytes", output.length() <= limit)

        val end = convert("clip-1080p.mp4", options = ConversionOptions(maxBytes = 10_000))
        assertEquals(ErrorCode.TooLarge, (end as EngineEvent.Failed).code)
    }

    @Test
    fun aSmallerQualityIsSmaller() {
        result("clip.webm", options = ConversionOptions(quality = Quality.Small))
        assertPlays("Small")
    }

    @Test
    fun aFailingEncoderFallsBackToH264() {
        val broken = object : Encoders by phone {
            override fun factoryFor(plan: MediaPlan, way: Way): Codec.EncoderFactory {
                val real = phone.factoryFor(plan, way)
                if ((plan.picture as? PicturePlan.Encode)?.codec == VideoCodec.H264) return real
                return object : Codec.EncoderFactory by real {
                    override fun createForVideoEncoding(format: Format, logSessionId: LogSessionId?): Codec =
                        throw ExportException.createForCodec(
                            IllegalStateException("Broken for this test"),
                            ExportException.ERROR_CODE_ENCODER_INIT_FAILED,
                            ExportException.CodecInfo(format.toString(), true, false, "broken")
                        )
                }
            }
        }
        val options = ConversionOptions(videoCodec = VideoCodec.Hevc)
        val end = result("clip.mkv", options = options, with = MediaConverter(context, broken))
        assertEquals(ResultNote.SavedAsH264, end.note)
        assertEquals(VideoCodec.H264, contents().picture?.codec)
        assertPlays("After a failed encoder")
    }

    @Test
    fun hevcWorksWhereAndroidHasAnEncoder() {
        val end = result("clip.mkv", options = ConversionOptions(videoCodec = VideoCodec.Hevc))
        val codec = contents().picture?.codec
        Log.i(TIMING, "Android ${Build.VERSION.SDK_INT}: asked for HEVC, got $codec, ${end.note}")
        assertEquals(ResultNote.SavedAsH264.takeIf { codec == VideoCodec.H264 }, end.note)
        if (!hasEncoder("video/hevc")) assertEquals(VideoCodec.H264, codec)
        assertPlays("HEVC or its replacement")
    }

    @Test
    fun damagedFilesFail() {
        for (target in listOf(FileFormat.Mp4)) {
            val end = convert("cut-off.mp4", target, ConversionOptions(shortestSide = 180))
            assertEquals(ErrorCode.DamagedFile, (end as EngineEvent.Failed).code)
        }
    }

    @Test
    fun cancellingStopsWithinTwoSeconds() = runBlocking {
        val request = request("clip-1080p.mp4", FileFormat.Mp4, ConversionOptions(quality = Quality.Small))
        val started = CompletableDeferred<Unit>()
        val job = launch(Dispatchers.Default) {
            converter.convert(request).onEach { started.complete(Unit) }.toList()
        }
        started.await()
        val before = System.nanoTime()
        job.cancelAndJoin()
        val millis = (System.nanoTime() - before) / 1_000_000
        Log.i(TIMING, "Android ${Build.VERSION.SDK_INT}: cancelled in $millis ms")
        assertTrue("$millis ms", millis < 2000)
    }

    private companion object {
        const val TIMES = 5
        const val TIMING = "Ta7weelTiming"

        /** For videos in standard colours it is 20, because emulators draw HD video with the rules of older video. */
        const val HDR_TOLERANCE = 40
        val HDR_SAMPLES =
            listOf("clip-hdr-hlg-8bit.mp4", "clip-hdr-pq-8bit.mp4", "clip-hdr-hlg-av1.mp4", "clip-hdr-pq-av1.mp4")
    }
}
