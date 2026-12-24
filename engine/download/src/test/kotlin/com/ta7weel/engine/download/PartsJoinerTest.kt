package com.ta7weel.engine.download

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.FileFormat
import com.ta7weel.testing.MediaSamples
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/** The files of a site that keeps picture and sound apart, made from the pieces of a stream. */
@RunWith(AndroidJUnit4::class)
class PartsJoinerTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @get:Rule
    val clock = RunningClock()

    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun file(name: String, vararg pieces: String) = temporary.newFile(name).apply {
        outputStream().use { output ->
            pieces.forEach { piece ->
                checkNotNull(PartsJoinerTest::class.java.getResourceAsStream("/streams/$piece")).use {
                    it.copyTo(output)
                }
            }
        }
    }

    private val picture by lazy {
        file("picture.mp4", "dash/start0.m4s", "dash/part0-1.m4s", "dash/part0-2.m4s", "dash/part0-3.m4s")
    }
    private val sound by lazy {
        file("sound.m4a", "dash/start1.m4s", "dash/part1-1.m4s", "dash/part1-2.m4s", "dash/part1-3.m4s")
    }

    private fun join(vararg parts: File, onlySound: Boolean = false) = runBlocking {
        PartsJoiner(context).join(parts.toList(), File(temporary.root, "joined.mp4"), onlySound)
    }

    private fun File.has(text: String) = text in readBytes().decodeToString()

    @Test
    fun pictureAndSoundBecomeOneFile() {
        val joined = join(picture, sound)
        assertEquals(FileFormat.Mp4, joined.format)
        assertTrue("${joined.durationMs}", joined.durationMs!! in 5_700..6_500)
        assertTrue(joined.file.has("avc1") && joined.file.has("mp4a"))
        assertFalse("In one piece", joined.file.has("moof"))
    }

    @Test
    fun soundInPiecesBecomesAnOrdinaryFile() {
        assertTrue(sound.has("moof"))
        val joined = join(sound)
        assertEquals(FileFormat.M4a, joined.format)
        assertTrue(joined.file.has("mp4a"))
        assertFalse(joined.file.has("moof") || joined.file.has("avc1"))
    }

    @Test
    fun piecesOfAStreamWithPictureOrSoundFitInToo() {
        val large = file("large.mp4", "hls/big-start.mp4", "hls/big0.m4s", "hls/big1.m4s", "hls/big2.m4s")
        val voice = file(
            "voice.m4a",
            "hls/sound-start.mp4",
            "hls/sound0.m4s",
            "hls/sound1.m4s",
            "hls/sound2.m4s",
            "hls/sound3.m4s"
        )
        val joined = join(large, voice)
        assertTrue("${joined.durationMs}", joined.durationMs!! in 5_700..6_500)
        assertTrue(joined.file.has("avc1") && joined.file.has("mp4a"))
    }

    @Test
    fun aVideoInTransportPiecesBecomesAnMp4() {
        val joined = join(file("complete.mp4", "ts/part0.ts", "ts/part1.ts", "ts/part2.ts"))
        assertEquals(FileFormat.Mp4, joined.format)
        assertTrue(joined.file.has("avc1") && joined.file.has("mp4a"))
    }

    @Test
    fun theSoundComesOutOfAVideo() {
        val joined = join(file("whole.mp4", "ts/part0.ts", "ts/part1.ts", "ts/part2.ts"), onlySound = true)
        assertEquals(FileFormat.M4a, joined.format)
        assertTrue(joined.file.has("mp4a"))
        assertFalse(joined.file.has("avc1") || joined.file.has("vide"))
    }

    /** Above 1080 lines YouTube has nothing else. */
    @Test
    fun theFormatsOfLargeVideosFitInToo() {
        val samples = MediaSamples(context)
        for ((name, mark) in listOf("clip.webm" to "vp09", "clip-hdr-hlg-av1.mp4" to "av01")) {
            val joined = join(samples.copyTo(temporary.root, name))
            assertEquals(name, FileFormat.Mp4, joined.format)
            assertTrue(name, joined.file.has(mark))
        }
    }

    @Test
    fun aPartThatIsNoVideoIsAProblem() {
        val page = temporary.newFile("page.mp4").apply { writeText("<html>Sorry</html>") }
        assertThrows(FileProblem::class.java) { join(page) }
    }
}
