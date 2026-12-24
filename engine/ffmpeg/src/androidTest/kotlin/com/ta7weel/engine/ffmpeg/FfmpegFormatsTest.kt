package com.ta7weel.engine.ffmpeg

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Process
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.MediaKind
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.ConvertRequest
import com.ta7weel.engine.api.EngineEvent
import com.ta7weel.engine.api.InputRef
import com.ta7weel.engine.api.Quality
import com.ta7weel.engine.api.Trim
import com.ta7weel.testing.MediaSamples
import com.ta7weel.testing.PictureSamples
import com.ta7weel.testing.assertLooksLike
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** FFmpeg as it runs on a phone: in its own process, with the encoder of Android. Nothing of it runs elsewhere. */
@RunWith(AndroidJUnit4::class)
class FfmpegFormatsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val tests: Context = InstrumentationRegistry.getInstrumentation().context
    private val samples = MediaSamples(tests)
    private val pictures = PictureSamples(tests)
    private val converter = FfmpegConverter(context)
    private val process = EngineProcess(context)
    private val folder = File(context.cacheDir, "ffmpeg")
    private val output = File(folder, "job/result")

    @Before
    fun prepare() {
        // A run that was stopped leaves its files.
        folder.deleteRecursively()
        assertTrue(File(folder, "job").mkdirs())
    }

    @After
    fun cleanUp() {
        folder.deleteRecursively()
    }

    private fun input(file: File) = InputRef(Uri.fromFile(file), checkNotNull(FileFormat.fromName(file.name)))

    private fun convert(
        input: File,
        target: FileFormat,
        options: ConversionOptions = ConversionOptions(),
        others: List<File> = emptyList()
    ): EngineEvent = runBlocking {
        output.delete()
        val started = System.nanoTime()
        val request = ConvertRequest(input(input), target, options, output, others.map(::input))
        val end = converter.convert(request).toList().last()
        val millis = (System.nanoTime() - started) / 1_000_000
        Log.i(
            TIMING,
            "Android ${Build.VERSION.SDK_INT}: ${input.name} to $target $end, $millis ms, ${output.length()} B"
        )
        end
    }

    private fun result(
        sample: String,
        target: FileFormat,
        options: ConversionOptions = ConversionOptions(),
        expectedMs: Long = MediaSamples.DURATION_MS,
        toleranceMs: Long = 150
    ): EngineEvent.Output {
        val end = convert(samples.copyTo(folder, sample), target, options)
        assertTrue("$sample to $target: $end", end is EngineEvent.Output)
        end as EngineEvent.Output
        val length = checkNotNull(end.durationMs)
        assertTrue("$sample to $target is $length ms long", abs(length - expectedMs) <= toleranceMs)
        assertEquals("$sample to $target left something", listOf("result"), output.parentFile?.list()?.toList())
        return end
    }

    /** What Android itself reads in the result. */
    private fun <T> read(use: (MediaMetadataRetriever) -> T): T {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(output.path)
            use(retriever)
        } finally {
            retriever.release()
        }
    }

    private fun MediaMetadataRetriever.text(key: Int): String? = extractMetadata(key)

    private fun assertPlays(what: String, startMs: Long = 0, lengthMs: Long = 3000) = read { retriever ->
        for (part in listOf(1, 5, 9)) {
            val time = lengthMs * part / 10
            val frame = checkNotNull(
                retriever.getFrameAtTime(time * 1000, MediaMetadataRetriever.OPTION_CLOSEST)
            ) { "$what shows nothing at $time ms" }
            val seen = MediaSamples.corners(frame.copy(Bitmap.Config.ARGB_8888, false))
            MediaSamples.assertRightColors(seen, what, COLOR_TOLERANCE)
            val shown = MediaSamples.timeOf(frame)
            assertTrue("$what shows $shown ms at $time ms", abs(shown - startMs - time) <= 200)
        }
    }

    /** Turns the result into samples and listens. The first second has 440 Hz, then come 880 and 1320. */
    private fun assertSounds(what: String, format: FileFormat) {
        val again = output.copyTo(File(folder, "again.${format.extension}"), overwrite = true)
        val end = convert(again, FileFormat.Wav)
        assertTrue("$what cannot be heard: $end", end is EngineEvent.Output)
        val bytes = output.readBytes()
        val file = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val channels = file.getShort(22).toInt()
        val rate = file.getInt(24)
        // FFmpeg writes its own name in front of the sound. "data" and a length come right before the first sample.
        val header = String(bytes, 0, 200, Charsets.ISO_8859_1).indexOf("data") + 8
        for ((second, expected) in listOf(440.0, 880.0, 1320.0).withIndex()) {
            val values = ((second + 0.3) * rate).toInt()..((second + 0.8) * rate).toInt()
            val heard = values.map { file.getShort(header + it * channels * 2).toInt() }
            val pitch = heard.zipWithNext().count { (a, b) -> a < 0 && b >= 0 } / 0.5
            assertEquals("$what in second $second", expected, pitch, 20.0)
        }
    }

    @Test
    fun aPhoneWith64BitsCanDoAllOfIt() = runBlocking {
        val offered = converter.capabilities()
        assertEquals(
            setOf(
                FileFormat.Mp4,
                FileFormat.Gif,
                FileFormat.WebP,
                FileFormat.Mp3,
                FileFormat.M4a,
                FileFormat.Wav,
                FileFormat.Flac,
                FileFormat.Ogg,
                FileFormat.Opus
            ),
            offered.map { it.target }.toSet()
        )
        assertTrue(converter.tiff.isPossible())
        assertNotEquals("FFmpeg runs in a process of its own", Process.myPid(), process.processId())
    }

    @Test
    fun aVoiceNoteBecomesAnMp3WithItsLengthAndTitle() {
        result("voice-note.opus", FileFormat.Mp3, toleranceMs = 60)
        read {
            assertEquals("رسالة \"one\"", it.text(MediaMetadataRetriever.METADATA_KEY_TITLE))
            assertEquals("Ta7weel's sample", it.text(MediaMetadataRetriever.METADATA_KEY_ARTIST))
            assertEquals("audio/mpeg", it.text(MediaMetadataRetriever.METADATA_KEY_MIMETYPE))
            val length = checkNotNull(it.text(MediaMetadataRetriever.METADATA_KEY_DURATION)).toLong()
            assertTrue("Android sees $length ms", abs(length - 3000) <= 100)
        }
        assertSounds("The voice note", FileFormat.Mp3)
    }

    @Test
    fun strangeNamesAreOnlyNames() {
        val names = listOf(
            "-y -i \"quoted\" 'and' \\slashed.opus",
            "رسالة صوتية من أمي.opus",
            "--help.opus",
            "%d ; rm -rf  \$HOME | fd:0.opus",
            "two\nlines.opus"
        )
        val sample = samples.copyTo(folder, "voice-note.opus")
        for (name in names) {
            val end = convert(sample.copyTo(File(folder, name)), FileFormat.Mp3)
            assertTrue("$name: $end", end is EngineEvent.Output)
        }
    }

    @Test
    fun everySoundBecomesEveryOther() {
        val targets = listOf(FileFormat.Mp3, FileFormat.Opus, FileFormat.Ogg, FileFormat.Flac, FileFormat.M4a)
        for (target in targets) {
            for (sample in listOf("sound.wma", "sound.flac")) {
                result(sample, target)
                assertSounds("$sample to $target", target)
            }
        }
        val sounds = listOf("sound.mp3", "sound.m4a", "sound.aac", "sound.ogg", "sound.wav", "surround.flac")
        for (sample in sounds + "clip.webm" + "clip.3gp") {
            result(sample, FileFormat.Mp3)
            assertSounds("$sample to MP3", FileFormat.Mp3)
        }
        // Nothing to hear in these, so only the length counts.
        result("sound.amr", FileFormat.Mp3)
        result("pause.amr", FileFormat.Mp3)
    }

    @Test
    fun aSongKeepsItsTitleAndCover() {
        for (target in listOf(FileFormat.Mp3, FileFormat.Flac, FileFormat.M4a, FileFormat.Ogg)) {
            result("song.m4a", target)
            read {
                val title = it.text(MediaMetadataRetriever.METADATA_KEY_TITLE)
                assertTrue("$target has the title $title", !title.isNullOrBlank())
                if (target != FileFormat.Ogg) assertTrue("$target has no cover", (it.embeddedPicture?.size ?: 0) > 100)
            }
        }
    }

    @Test
    fun oldVideosBecomeMp4() {
        for (sample in listOf("old.avi", "old.flv", "old.wmv", "old.mpg")) {
            val end = result(sample, FileFormat.Mp4, toleranceMs = 300)
            assertEquals("$sample has pixels that are not square", 320 to 240, end.width to end.height)
            assertPlays(sample)
            assertSounds(sample, FileFormat.Mp4)
        }
        // This one only gets another container.
        result("camera.ts", FileFormat.Mp4, toleranceMs = 300)
        assertPlays("camera.ts")
    }

    @Test
    fun whatAndroidReadsItselfWorksHereToo() {
        val turned = result("clip-turned.mov", FileFormat.Mp4, ConversionOptions(shortestSide = 180))
        assertEquals(180 to 240, turned.width to turned.height)
        assertPlays("A turned video")

        result("clip.mkv", FileFormat.Mp4, ConversionOptions(trim = Trim(1400, 2600)), expectedMs = 1200)
        assertPlays("A part", startMs = 1400, lengthMs = 1200)

        val limit = 60_000L
        result("clip-1080p.mp4", FileFormat.Mp4, ConversionOptions(maxBytes = limit))
        assertTrue("${output.length()} bytes", output.length() <= limit)
    }

    @Test
    fun aVideoBecomesAGifAndAWebP() {
        for (target in listOf(FileFormat.Gif, FileFormat.WebP)) {
            val end = result("clip.mkv", target, ConversionOptions(longestSide = 240, framesPerSecond = 10))
            assertEquals("$target", 240 to 180, end.width to end.height)
            val first = moving("$target")
            MediaSamples.assertRightColors(MediaSamples.corners(first), "$target", COLOR_TOLERANCE)
            // What moves can come back as a video.
            if (target == FileFormat.Gif) {
                val gif = output.copyTo(File(folder, "again.gif"), overwrite = true)
                val back = convert(gif, FileFormat.Mp4)
                assertTrue("GIF to MP4: $back", back is EngineEvent.Output)
                assertPlays("GIF to MP4")
            }
        }
    }

    @Test
    fun picturesOfDifferentKindsBecomeOneThatMoves() {
        val files = listOf("photo.jpg", "turned-6.jpg", "see-through.png").map { pictures.copyTo(folder, it) }
        for (target in listOf(FileFormat.Gif, FileFormat.WebP)) {
            val options = ConversionOptions(longestSide = 320, moving = true, pictureMs = 1000)
            val end = convert(files.first(), target, options, files.drop(1))
            assertTrue("$target: $end", end is EngineEvent.Output)
            end as EngineEvent.Output
            assertEquals(320 to 240, end.width to end.height)
            assertEquals("$target", 3000.0, checkNotNull(end.durationMs).toDouble(), 100.0)
            assertLooksLike(pictures.reference(), moving("$target of pictures"), "$target", 0.75, 12)
        }
    }

    /** The first picture of the result, drawn by Android. */
    private fun moving(what: String): Bitmap {
        val drawing: Drawable = ImageDecoder.decodeDrawable(ImageDecoder.createSource(output)) { decoder, _, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        assertTrue("$what does not move", drawing is AnimatedImageDrawable)
        val picture = Bitmap.createBitmap(drawing.intrinsicWidth, drawing.intrinsicHeight, Bitmap.Config.ARGB_8888)
        drawing.setBounds(0, 0, picture.width, picture.height)
        drawing.draw(Canvas(picture))
        return picture
    }

    @Test
    fun aTiffIsOpenedOrNamed() = runBlocking {
        for (sample in listOf("photo.tiff", "turned.tiff")) {
            assertLooksLike(pictures.reference(), tiff(sample), sample)
        }
        val clear = tiff("see-through.tiff")
        assertEquals(Color.TRANSPARENT, clear.getPixel(10, 10))
        assertEquals(255, Color.alpha(clear.getPixel(100, 100)))
        val inside = assertThrows(FileProblem::class.java) { runBlocking { tiff("jpeg-inside.tiff") } }
        assertEquals(ErrorCode.UnsupportedFormat, inside.code)
    }

    private suspend fun tiff(sample: String): Bitmap {
        output.delete()
        converter.tiff.open(Uri.fromFile(pictures.copyTo(folder, sample)), null, output)
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(output)) { decoder, _, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }

    @Test
    fun damagedAndSilentFilesGetTheRightError() {
        fun code(sample: String, target: FileFormat) =
            (convert(samples.copyTo(folder, sample), target) as? EngineEvent.Failed)?.code
        assertEquals(ErrorCode.DamagedFile, code("cut-off.mp4", FileFormat.Mp4))
        assertEquals(ErrorCode.NoSound, code("silent.mp4", FileFormat.Mp3))
        val nonsense = File(folder, "nonsense.avi").apply { writeBytes(ByteArray(5000) { (it * 7).toByte() }) }
        assertEquals(ErrorCode.DamagedFile, (convert(nonsense, FileFormat.Mp4) as EngineEvent.Failed).code)
        assertNull(runBlocking { converter.probe(input(nonsense)) })
    }

    /** A conversion that takes long enough to do something to it. */
    private fun longRequest() = ConvertRequest(
        input(samples.copyTo(folder, "clip-1080p.mp4")),
        FileFormat.WebP,
        ConversionOptions(quality = Quality.High, longestSide = 1920, framesPerSecond = 50),
        output
    )

    @Test
    fun cancellingStopsWithinTwoSeconds() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val job = launch(Dispatchers.Default) {
            converter.convert(longRequest()).onEach { started.complete(Unit) }.toList()
        }
        started.await()
        val before = System.nanoTime()
        job.cancelAndJoin()
        val millis = (System.nanoTime() - before) / 1_000_000
        Log.i(TIMING, "Android ${Build.VERSION.SDK_INT}: cancelled in $millis ms")
        assertTrue("$millis ms", millis < 2000)
        assertTrue(convert(File(folder, "clip-1080p.mp4"), FileFormat.Mp3) is EngineEvent.Output)
    }

    /** Signal 11 is what a fault inside FFmpeg looks like. */
    @Test
    fun aCrashOfFfmpegFailsOneConversionAndTheNextOneWorks() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val broken = async(Dispatchers.Default) {
            converter.convert(longRequest()).onEach { started.complete(Unit) }.toList().last()
        }
        started.await()
        Process.sendSignal(checkNotNull(process.processId()), SIGNAL_SEGV)
        val end = broken.await()
        Log.i(TIMING, "Android ${Build.VERSION.SDK_INT}: after the crash $end")
        assertEquals(ErrorCode.Unknown, (end as EngineEvent.Failed).code)
        assertTrue(end.toString(), "process of FFmpeg ended" in end.toString())
        result("voice-note.opus", FileFormat.Mp3)
        Unit
    }

    @Test
    fun severalAtOnceWaitForEachOther() = runBlocking {
        val sample = samples.copyTo(folder, "voice-note.opus")
        val ends = List(3) { number ->
            async(Dispatchers.Default) {
                val own = File(folder, "job-$number").apply { mkdirs() }
                val request = ConvertRequest(input(sample), FileFormat.Mp3, ConversionOptions(), File(own, "result"))
                converter.convert(request).toList().last()
            }
        }.map { it.await() }
        assertTrue("$ends", ends.all { it is EngineEvent.Output })
        assertEquals(MediaKind.Audio, FileFormat.Mp3.kind)
    }

    private companion object {
        const val TIMING = "Ta7weelTiming"
        const val COLOR_TOLERANCE = 25
        const val SIGNAL_SEGV = 11
    }
}
