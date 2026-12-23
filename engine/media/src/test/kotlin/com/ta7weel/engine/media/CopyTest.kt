package com.ta7weel.engine.media

import android.content.Context
import android.media.metrics.LogSessionId
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.inspector.MediaExtractorCompat
import androidx.media3.transformer.Codec
import androidx.test.core.app.ApplicationProvider
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.ConvertRequest
import com.ta7weel.engine.api.EngineEvent
import com.ta7weel.engine.api.InputRef
import com.ta7weel.engine.api.Trim
import com.ta7weel.engine.api.VideoCodec
import com.ta7weel.testing.MediaSamples
import java.io.File
import java.nio.ByteBuffer
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowSystemClock

/** Nothing here can encode: the tests run without a phone, and asking for an encoder makes them fail. */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
class CopyTest {
    @get:Rule val folder = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val media = MediaSamples(context)
    private val converter = MediaConverter(context, NoEncoders)

    private object NoEncoders : Encoders {
        override fun videoCodecs() = setOf(VideoCodec.H264)
        override fun canWriteSound() = true
        override fun factoryFor(plan: MediaPlan, way: Way) = object : Codec.EncoderFactory {
            override fun createForAudioEncoding(format: Format, logSessionId: LogSessionId?) =
                throw AssertionError("The sound was encoded")

            override fun createForVideoEncoding(format: Format, logSessionId: LogSessionId?) =
                throw AssertionError("The picture was encoded")
        }
    }

    private fun convert(input: File, target: FileFormat, options: ConversionOptions = ConversionOptions()) =
        File(folder.root, "output.${target.extension}").let { output ->
            val source = InputRef(Uri.fromFile(input), checkNotNull(FileFormat.fromName(input.name)))
            val events = runBlocking {
                val events = async(Dispatchers.Default) {
                    converter.convert(ConvertRequest(source, target, options, output)).toList()
                }
                // Robolectric's clock stands still, and Media3 waits by it.
                while (!events.isCompleted) {
                    ShadowSystemClock.advanceBy(Duration.ofMillis(10))
                    Thread.sleep(1)
                }
                events.await()
            }
            events.last() to output
        }

    @Test
    fun `an MKV with H264 becomes an MP4 with exactly the same picture and sound`() {
        val input = media.copyTo(folder.root, "clip.mkv")
        val (end, output) = convert(input, FileFormat.Mp4)

        assertTrue("$end", end is EngineEvent.Output)
        end as EngineEvent.Output
        assertEquals(320, end.width)
        assertEquals(240, end.height)
        assertEquals(3000.0, end.durationMs!!.toDouble(), 100.0)
        assertEquals("ftyp", output.readBytes().copyOfRange(4, 8).decodeToString())
        assertTrue("${output.length()} bytes from ${input.length()}", output.length() < input.length() * 11 / 10)
        for (kind in listOf("video/avc", "audio/mp4a-latm")) {
            val before = samplesOf(input, kind)
            val after = samplesOf(output, kind)
            assertTrue("$kind has ${before.size} samples", before.size >= 90)
            assertEquals(kind, before.size, after.size)
            before.zip(after).forEach { (a, b) -> assertArrayEquals(kind, a, b) }
        }
    }

    private fun output(end: EngineEvent): EngineEvent.Output {
        assertTrue("$end", end is EngineEvent.Output)
        return end as EngineEvent.Output
    }

    @Test
    fun `a part that starts where a video can start is copied`() {
        val input = media.copyTo(folder.root, "clip.mkv")
        val (end, output) = convert(input, FileFormat.Mp4, ConversionOptions(trim = Trim(1000, 2500)))

        assertEquals(1500.0, output(end).durationMs!!.toDouble(), 200.0)
        val before = samplesOf(input, "video/avc")
        val after = samplesOf(output, "video/avc")
        assertArrayEquals(before[30], after.first())
        assertTrue("${after.size} pictures", after.size in 42..46)
    }

    @Test
    fun `a start just before that moment moves to it`() {
        val input = media.copyTo(folder.root, "silent.mp4")
        val (end, output) = convert(input, FileFormat.Mp4, ConversionOptions(trim = Trim(1800)))

        assertEquals(1000.0, output(end).durationMs!!.toDouble(), 50.0)
        assertArrayEquals(samplesOf(input, "video/avc")[60], samplesOf(output, "video/avc").first())
    }

    @Test
    fun `any other start needs an encoder`() {
        val input = media.copyTo(folder.root, "silent.mp4")
        val planner = MediaPlanner(MediaReader(context).look(Uri.fromFile(input)), FileFormat.Mp4, trimmed(1200))
        val keyframe = MediaReader(context).keyframeFrom(Uri.fromFile(input), 1_200_000)

        assertEquals(2_000_000L, keyframe)
        assertTrue(planner.plan(keyframe).picture is PicturePlan.Encode)
        assertEquals(1_200_000L, planner.plan(keyframe).startUs)
    }

    private fun trimmed(startMs: Long) = ConversionOptions(trim = Trim(startMs))

    @Test
    fun `without the sound only the picture is copied`() {
        val input = media.copyTo(folder.root, "clip.mkv")
        val (end, output) = convert(input, FileFormat.Mp4, ConversionOptions(mute = true))

        output(end)
        val contents = MediaReader(context).look(Uri.fromFile(output))
        assertNull(contents.sound)
        assertEquals(320, contents.picture?.width)
    }

    @Test
    fun `the sound of a video becomes an M4A without being encoded`() {
        val input = media.copyTo(folder.root, "clip.mkv")
        val (end, output) = convert(input, FileFormat.M4a)

        assertNull(output(end).width)
        assertEquals("ftypM4A ", output.readBytes().copyOfRange(4, 12).decodeToString())
        val before = samplesOf(input, "audio/mp4a-latm")
        val after = samplesOf(output, "audio/mp4a-latm")
        assertEquals(before.size, after.size)
    }

    @Test
    fun `a turned video stays turned, and loses its place and title`() {
        val input = media.copyTo(folder.root, "clip-turned.mov")
        val (end, output) = convert(input, FileFormat.Mp4)

        assertEquals(240 to 320, output(end).run { width to height })
        val text = output.readBytes().toString(Charsets.ISO_8859_1)
        assertFalse("+15.5" in text)
        assertFalse("Sample owner" in text)
        assertNotEquals(2026_07, yearAndMonthOf(output))
    }

    @Test
    fun `the place and the date stay when they are wanted`() {
        val input = media.copyTo(folder.root, "clip-turned.mov")
        val options = ConversionOptions(keepLocation = true, keepDetails = true)
        val (end, output) = convert(input, FileFormat.Mp4, options)

        output(end)
        assertTrue("+15.5" in output.readBytes().toString(Charsets.ISO_8859_1))
        assertEquals(2026_07, yearAndMonthOf(output))
    }

    /** Reads the seconds since 1904 from the box that describes the whole file. */
    private fun yearAndMonthOf(file: File): Int {
        val bytes = file.readBytes()
        val start = bytes.toString(Charsets.ISO_8859_1).indexOf("mvhd")
        val seconds = ByteBuffer.wrap(bytes, start + 8, 4).int.toLong() and 0xFFFF_FFFF
        val date = LocalDateTime.ofEpochSecond(seconds - 2_082_844_800, 0, ZoneOffset.UTC)
        return date.year * 100 + date.monthValue
    }

    @Test
    fun `uneven pictures keep their times`() {
        val input = media.copyTo(folder.root, "clip-uneven.mp4")
        val (end, output) = convert(input, FileFormat.Mp4)

        assertEquals(3000.0, output(end).durationMs!!.toDouble(), 100.0)
        assertEquals(samplesOf(input, "video/avc").size, samplesOf(output, "video/avc").size)
    }

    @Test
    fun `HDR and HEVC are copied only when HDR stays`() {
        val input = media.copyTo(folder.root, "clip-hdr-hlg.mp4")
        val contents = MediaReader(context).look(Uri.fromFile(input))
        assertEquals(Curve.Hlg, contents.picture?.curve)
        assertTrue(MediaPlanner(contents, FileFormat.Mp4, ConversionOptions()).plan().picture is PicturePlan.Encode)

        val (end, output) = convert(input, FileFormat.Mp4, ConversionOptions(keepHdr = true))
        output(end)
        assertEquals(Curve.Hlg, MediaReader(context).look(Uri.fromFile(output)).picture?.curve)
    }

    @Test
    fun `half a file is damaged`() {
        val (end, _) = convert(media.copyTo(folder.root, "cut-off.mp4"), FileFormat.Mp4)
        assertEquals(ErrorCode.DamagedFile, (end as EngineEvent.Failed).code)
    }

    @Test
    fun `a file that only says it is a video is damaged`() {
        val input = File(folder.root, "text.mp4").apply { writeText("This is no video. ".repeat(100)) }
        val (end, _) = convert(input, FileFormat.Mp4)
        assertEquals(ErrorCode.DamagedFile, (end as EngineEvent.Failed).code)
    }

    @Test
    fun `there is no sound in a silent video`() {
        for (target in listOf(FileFormat.M4a, FileFormat.Wav)) {
            val (end, _) = convert(media.copyTo(folder.root, "silent.mp4"), target)
            assertEquals(ErrorCode.NoSound, (end as EngineEvent.Failed).code)
        }
    }

    @Test
    fun `a WAV keeps every sample, and exactly the chosen part`() {
        val input = media.copyTo(folder.root, "sound.wav")
        val (_, whole) = convert(input, FileFormat.Wav)
        val sound = input.readBytes().takeLast(48_000)
        assertEquals(48_044, whole.length())
        assertEquals(sound, whole.readBytes().drop(44))

        val (end, part) = convert(input, FileFormat.Wav, ConversionOptions(trim = Trim(500, 1250)))
        assertEquals(750L, output(end).durationMs)
        assertEquals(sound.subList(8_000, 20_000), part.readBytes().drop(44))
    }

    @Test
    fun `every sample file can be looked into`() {
        val hdr = listOf("clip-hdr-pq.mp4", "clip-hdr-hlg-av1.mp4", "clip-hdr-pq-av1.mp4", "clip-hdr-pq-8bit.mp4")
        val videos = listOf("clip.mkv", "clip.webm", "clip.3gp", "clip-hevc.mov", "clip-1080p.mp4") + hdr
        val sounds = listOf("mp3", "m4a", "aac", "opus", "ogg", "wav", "flac", "amr").map { "sound.$it" }
        for (name in videos + sounds + "surround.flac") {
            val input = InputRef(Uri.fromFile(media.copyTo(folder.root, name)), checkNotNull(FileFormat.fromName(name)))
            val info = runBlocking { checkNotNull(converter.probe(input)) { name } }
            assertEquals(name, name in videos, info.hasPicture)
            assertTrue(name, info.hasSound)
            assertEquals(name, name in hdr, info.hdr)
            assertEquals(name, 3000.0, (info.durationMs ?: 3000).toDouble(), 100.0)
            val measured = runBlocking { withTimeout(10_000) { MediaReader(context).measure(input) / 1000 } }
            assertEquals("$name, measured", 3000.0, measured.toDouble(), 100.0)
            println("$name: $info ${MediaReader(context).look(input.uri)}")
        }
    }

    private fun samplesOf(file: File, mimeType: String): List<ByteArray> {
        val extractor = MediaExtractorCompat(context)
        return extractor.use {
            extractor.setDataSource(file.path)
            extractor.selectTrack(extractor.formats().indexOfFirst { it.mimeType == mimeType })
            buildList {
                while (extractor.sampleTime >= 0) {
                    val buffer = ByteBuffer.allocateDirect(extractor.sampleSize.toInt())
                    extractor.readSampleData(buffer, 0)
                    add(ByteArray(buffer.remaining()).also(buffer::get))
                    extractor.advance()
                }
            }
        }
    }
}
