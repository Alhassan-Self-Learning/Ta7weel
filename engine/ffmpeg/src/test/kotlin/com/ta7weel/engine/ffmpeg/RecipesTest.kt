package com.ta7weel.engine.ffmpeg

import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.Quality
import com.ta7weel.engine.api.Trim
import com.ta7weel.engine.api.Turn
import com.ta7weel.engine.api.VideoCodec
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RecipesTest {
    private val song = Facts(
        durationMs = 180_000,
        picture = null,
        sound = Facts.Sound("aac", channels = 2, sampleRate = 44_100, bitrate = 128_000),
        cover = 1,
        tags = mapOf("title" to "-y \"; rm -rf /", Facts.PLACE to "+23.6+58.5/", Facts.RECORDED_AT to "2026-07-15")
    )
    private val video = Facts(
        durationMs = 60_000,
        picture = Facts.Picture("mpeg4", 640, 480, 25.0, 1_500_000),
        sound = Facts.Sound("mp3", channels = 2, sampleRate = 44_100, bitrate = 128_000),
        tags = song.tags
    )
    private val output = File("/staging/result.new")

    private fun recipes(facts: Facts, target: FileFormat, options: ConversionOptions = ConversionOptions()) =
        Recipes(CommandFile.Own(File("/staging/-a \"b\" م.mp3")), facts, target, options)

    @Test
    fun `no name and no title is ever part of a command`() {
        val tags = File("/staging/tags")
        val steps = File("/work/steps")
        val commands = listOf(
            recipes(song, FileFormat.Mp3).sound(tags, output),
            recipes(video, FileFormat.Mp4).run { video(planVideo(), null, tags, output) },
            recipes(video, FileFormat.Gif).gif(File("/staging/palette"), output),
            recipes(video, FileFormat.WebP).webP(steps, output),
            Facts.command(CommandFile.Own(File("/staging/secret")))
        )
        commands.forEach { command ->
            assertTrue("$command", command.words.none { "/staging" in it || "rm -rf" in it || "م" in it })
            command.files.keys.forEach { assertEquals("The number of the file goes here", "", command.words[it]) }
            assertEquals("Each file has its number", command.files.size, command.words.count { it == "-fd" })
        }
    }

    @Test
    fun `a title cannot add lines of its own to the list of titles`() {
        val file = Recipes.tagFile(mapOf("title" to "a=b;c#d\\e\nartist=x"))
        assertEquals(";FFMETADATA1\ntitle=a\\=b\\;c\\#d\\\\e\\\nartist\\=x\n", file)
    }

    @Test
    fun `a song keeps its title and never its place`() {
        assertEquals(setOf("title"), recipes(song, FileFormat.Mp3).tags.keys)
        assertEquals(setOf("title"), recipes(song, FileFormat.Ogg, ConversionOptions(keepLocation = true)).tags.keys)
        assertEquals("WAV has no place for it", emptySet<String>(), recipes(song, FileFormat.Wav).tags.keys)
        assertEquals("The title of a video", emptySet<String>(), recipes(video, FileFormat.Mp3).tags.keys)
    }

    @Test
    fun `a video keeps its place and date only when the user wants that`() {
        fun kept(options: ConversionOptions) = recipes(video, FileFormat.Mp4, options).tags.keys
        assertEquals(emptySet<String>(), kept(ConversionOptions()))
        assertEquals(setOf(Facts.PLACE), kept(ConversionOptions(keepLocation = true)))
        assertEquals(setOf(Facts.RECORDED_AT), kept(ConversionOptions(keepDetails = true)))
    }

    @Test
    fun `the cover goes on only where players look for it`() {
        assertTrue("0:1" in recipes(song, FileFormat.Mp3).sound(null, output).words)
        assertTrue("0:1" in recipes(song, FileFormat.Flac).sound(null, output).words)
        assertFalse("0:1" in recipes(song, FileFormat.Opus).sound(null, output).words)
    }

    @Test
    fun `sound that is right already is copied`() {
        fun words(options: ConversionOptions) = recipes(song, FileFormat.M4a, options).sound(null, output).words
        assertTrue("copy" in words(ConversionOptions()).run { subList(indexOf("-c:a"), size) })
        assertTrue("aac" in words(ConversionOptions(quality = Quality.Small)))
    }

    @Test
    fun `without sound there is no sound file and without a picture no video`() {
        val silent = assertThrows(FileProblem::class.java) { recipes(video.copy(sound = null), FileFormat.Mp3) }
        assertEquals(ErrorCode.NoSound, silent.code)
        val dark = assertThrows(FileProblem::class.java) { recipes(song, FileFormat.Mp4) }
        assertEquals(ErrorCode.UnsupportedFormat, dark.code)
    }

    @Test
    fun `H264 is copied unless something about the video has to change`() {
        val picture = Facts.Picture("h264", 1280, 720, 30.0, 4_000_000)
        fun copies(options: ConversionOptions = ConversionOptions(), new: Facts.Picture = picture) =
            recipes(video.copy(picture = new), FileFormat.Mp4, options).copiesPicture
        assertTrue(copies())
        assertTrue("Nothing is made larger", copies(ConversionOptions(shortestSide = 1080)))
        assertFalse(copies(ConversionOptions(shortestSide = 480)))
        assertFalse(copies(ConversionOptions(trim = Trim(1000))))
        assertFalse(copies(ConversionOptions(turn = Turn.Right)))
        assertFalse(copies(ConversionOptions(maxBytes = 1_000_000)))
        assertFalse(copies(new = picture.copy(interlaced = true)))
        assertFalse(copies(new = picture.copy(plain = false)))
        assertFalse(copies(new = picture.copy(codec = "wmv3")))
        assertFalse(copies(ConversionOptions(videoCodec = VideoCodec.H264), picture.copy(codec = "hevc")))
    }

    @Test
    fun `a limit is shared by picture and sound`() {
        val recipes = recipes(video, FileFormat.Mp4, ConversionOptions(maxBytes = 3_000_000))
        val plan = recipes.planVideo()
        assertTrue("$plan", (plan.bitrate + checkNotNull(plan.soundBitrate)) * 60L / 8 <= 3_000_000)
        assertTrue("$plan is even", plan.width % 2 == 0 && plan.height % 2 == 0)
        val tooSmall = recipes(video, FileFormat.Mp4, ConversionOptions(maxBytes = 100_000))
        assertEquals(ErrorCode.TooLarge, assertThrows(FileProblem::class.java) { tooSmall.planVideo() }.code)
    }

    @Test
    fun `an old video never gets more bits than it needs`() {
        val plan = recipes(video, FileFormat.Mp4).planVideo()
        assertEquals(640 to 480, plan.width to plan.height)
        assertTrue("$plan", plan.bitrate in 900_000..1_725_000)
    }

    @Test
    fun `a GIF is small enough to send unless the user wants more`() {
        assertEquals(480 to 360, recipes(video, FileFormat.Gif).movingSize)
        assertEquals(640 to 480, recipes(video, FileFormat.Gif, ConversionOptions(longestSide = 720)).movingSize)
        val filters = recipes(video, FileFormat.Gif).palette(output).words.first { "palettegen" in it }
        assertTrue(filters, filters.startsWith("fps=15,scale=480:360"))
        val fast = recipes(video, FileFormat.Gif, ConversionOptions(framesPerSecond = 50)).palette(output)
        assertTrue("No more than the video has", fast.words.any { it.startsWith("fps=25.0") })
    }

    @Test
    fun `cutting happens before anything is decoded`() {
        val command = recipes(video, FileFormat.Mp3, ConversionOptions(trim = Trim(1500, 4000))).sound(null, output)
        val words = command.words
        assertEquals("1500ms", words[words.indexOf("-ss") + 1])
        assertEquals("2500ms", words[words.indexOf("-t") + 1])
        assertTrue(words.indexOf("-t") < words.indexOf("-i"))
        val late = assertThrows(FileProblem::class.java) {
            recipes(video, FileFormat.Mp3, ConversionOptions(trim = Trim(70_000)))
        }
        assertEquals(ErrorCode.DamagedFile, late.code)
    }

    @Test
    fun `estimates are only given when they mean something`() {
        assertNull(recipes(video, FileFormat.Gif).estimate())
        assertNull(recipes(song, FileFormat.Flac).estimate())
        val mp3 = checkNotNull(recipes(song, FileFormat.Mp3).estimate())
        assertTrue("${mp3.bytes}", mp3.losesQuality && mp3.bytes in 4_000_000..6_000_000)
        assertEquals(180L * 44_100 * 4, recipes(song, FileFormat.Wav).estimate()?.bytes)
    }
}
