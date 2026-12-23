package com.ta7weel.engine.media

import androidx.media3.common.MimeTypes
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.Quality
import com.ta7weel.engine.api.Trim
import com.ta7weel.engine.api.VideoCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** What is copied, what is encoded again, and how large it gets. No file and no codec is needed to decide that. */
class MediaPlannerTest {
    private val picture = Picture(MimeTypes.VIDEO_H264, 1920, 1080, 30f, 16_000_000, null, MINUTE_US)
    private val sound = Sound(MimeTypes.AUDIO_AAC, 2, 48_000, 128_000, MINUTE_US)

    private fun planner(
        options: ConversionOptions = ConversionOptions(),
        target: FileFormat = FileFormat.Mp4,
        picture: Picture? = this.picture,
        sound: Sound? = this.sound
    ) = MediaPlanner(Contents(1, MINUTE_US, picture, sound, canSeek = true), target, options)

    private fun encoded(options: ConversionOptions, picture: Picture = this.picture) =
        planner(options, picture = picture).plan().picture as PicturePlan.Encode

    private fun codeOf(block: () -> Unit) = assertThrows(FileProblem::class.java, block).code

    @Test
    fun `nothing is encoded without a reason`() {
        val plan = planner().plan()
        assertEquals(PicturePlan.Copy to SoundPlan.Copy, plan.picture to plan.sound)
        val estimate = checkNotNull(plan.estimate)
        assertFalse(estimate.losesQuality)
        assertEquals(16_128_000.0 * 60 / 8, estimate.bytes.toDouble(), 2_000_000.0)
        assertEquals(
            "Not made larger",
            PicturePlan.Copy,
            planner(ConversionOptions(shortestSide = 2160)).plan().picture
        )
        val same = ConversionOptions(shortestSide = 1080, videoCodec = VideoCodec.H264)
        assertEquals(PicturePlan.Copy, planner(same).plan().picture)
    }

    @Test
    fun `720p is the shorter side, whichever way the video is held`() {
        val smaller = encoded(ConversionOptions(shortestSide = 720))
        assertEquals(1280 to 720, smaller.width to smaller.height)
        val upright = encoded(ConversionOptions(shortestSide = 720), picture.copy(width = 1080, height = 1920))
        assertEquals(720 to 1280, upright.width to upright.height)
        val odd = encoded(ConversionOptions(shortestSide = 480), picture.copy(width = 1917, height = 1079))
        assertTrue("$odd", odd.width % 2 == 0 && odd.height % 2 == 0)
    }

    @Test
    fun `less quality needs less space, and a small video never grows`() {
        val rates = Quality.entries.map { encoded(ConversionOptions(it, shortestSide = 720)).bitrate }
        assertEquals(rates.sortedDescending(), rates)
        assertEquals(3, rates.distinct().size)
        val modest = picture.copy(bitrate = 900_000)
        assertEquals(PicturePlan.Copy, planner(ConversionOptions(Quality.Small), picture = modest).plan().picture)
        assertTrue(encoded(ConversionOptions(shortestSide = 720), modest).bitrate < 900_000)
    }

    @Test
    fun `HDR gets standard colours, unless it is kept with a codec that can`() {
        val hdr = picture.copy(mimeType = MimeTypes.VIDEO_H265, curve = Curve.entries.first())
        assertEquals(VideoCodec.H264 to false, encoded(ConversionOptions(), hdr).let { it.codec to it.keepHdr })
        assertEquals(PicturePlan.Copy, planner(ConversionOptions(keepHdr = true), picture = hdr).plan().picture)
        val smaller = ConversionOptions(keepHdr = true, shortestSide = 720, videoCodec = VideoCodec.H264)
        assertEquals(VideoCodec.Hevc to true, encoded(smaller, hdr).let { it.codec to it.keepHdr })
    }

    @Test
    fun `a video format is changed when another one was chosen or few phones play it`() {
        assertEquals(VideoCodec.Hevc, encoded(ConversionOptions(videoCodec = VideoCodec.Hevc)).codec)
        val av1 = picture.copy(mimeType = MimeTypes.VIDEO_AV1)
        assertEquals(VideoCodec.H264, encoded(ConversionOptions(), av1).codec)
        val kept = planner(ConversionOptions(videoCodec = VideoCodec.Av1), picture = av1).plan()
        assertEquals(PicturePlan.Copy, kept.picture)
        assertEquals(VideoCodec.H264, encoded(ConversionOptions(), picture.copy(mimeType = MimeTypes.VIDEO_VP9)).codec)
    }

    @Test
    fun `only a start far from any possible one needs an encoder`() {
        val planner = planner(ConversionOptions(trim = Trim(10_000, 20_000)))
        assertTrue(planner.needsKeyframe)
        val near = planner.plan(keyframeUs = 10_200_000)
        assertEquals(PicturePlan.Copy, near.picture)
        assertEquals(10_200_000L to 9_800_000L, near.startUs to near.durationUs)
        val far = planner.plan(keyframeUs = 12_000_000)
        assertTrue(far.picture is PicturePlan.Encode)
        assertEquals(10_000_000L to 10_000_000L, far.startUs to far.durationUs)
        assertFalse(planner(ConversionOptions(trim = Trim(0, 20_000))).needsKeyframe)
    }

    @Test
    fun `a limit is kept by making the video smaller, or refused`() {
        val limit = 16_000_000L
        val plan = planner(ConversionOptions(shortestSide = 720, maxBytes = limit)).plan()
        assertTrue("${plan.bytes}", checkNotNull(plan.bytes) in limit / 2..limit)
        val small = planner(ConversionOptions(maxBytes = 5_000_000)).plan()
        val shrunk = small.picture as PicturePlan.Encode
        assertTrue("$shrunk", shrunk.height < 1080 && checkNotNull(small.bytes) <= 5_000_000)
        val fits = planner(ConversionOptions(maxBytes = 500_000_000)).plan()
        assertEquals("It is small enough already", PicturePlan.Copy, fits.picture)
        assertEquals(ErrorCode.TooLarge, codeOf { planner(ConversionOptions(maxBytes = 100_000)).plan() })
    }

    @Test
    fun `sound is copied, encoded or written out`() {
        val m4a = planner(target = FileFormat.M4a).plan()
        assertNull(m4a.picture)
        assertEquals(SoundPlan.Copy, m4a.sound)
        val opus = sound.copy(mimeType = MimeTypes.AUDIO_OPUS, bitrate = 64_000)
        val encoded = planner(target = FileFormat.M4a, sound = opus).plan()
        assertEquals("Hardly more than it has", SoundPlan.Encode(96_000), encoded.sound)
        val wav = planner(target = FileFormat.Wav).plan()
        assertEquals(SoundPlan.Samples, wav.sound)
        assertEquals(48_000.0 * 2 * 2 * 60, checkNotNull(wav.bytes).toDouble(), 200_000.0)
        val speech = sound.copy(mimeType = MimeTypes.AUDIO_AMR_NB, channels = 1, sampleRate = 8_000, bitrate = null)
        assertEquals(
            "AAC takes no more",
            SoundPlan.Encode(24_000),
            planner(target = FileFormat.M4a, sound = speech).plan().sound
        )
    }

    @Test
    fun `there has to be something left`() {
        assertEquals(ErrorCode.NoSound, codeOf { planner(target = FileFormat.M4a, sound = null) })
        assertEquals(ErrorCode.NoSound, codeOf { planner(ConversionOptions(mute = true), picture = null) })
        assertEquals(ErrorCode.DamagedFile, codeOf { planner(ConversionOptions(trim = Trim(70_000))) })
    }

    private companion object {
        const val MINUTE_US = 60_000_000L
    }
}
