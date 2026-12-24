package com.ta7weel.engine.api

import android.net.Uri
import com.ta7weel.core.model.FileFormat
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ConversionPlannerTest {
    private val photos = setOf(FileFormat.Jpeg, FileFormat.Heic, FileFormat.Gif)

    private val converter = object : Converter {
        var checks = 0
        override val id = EngineId.Image

        override suspend fun capabilities(): Set<Capability> {
            checks++
            delay(1000)
            return setOf(
                Capability(id, FileFormat.Jpeg, photos),
                Capability(id, FileFormat.WebP, photos),
                Capability(
                    id,
                    FileFormat.Mp4,
                    setOf(FileFormat.Gif),
                    videoCodecs = setOf(VideoCodec.Hevc, VideoCodec.H264)
                )
            )
        }

        override suspend fun probe(input: InputRef) = MediaInfo(4, 3)
        override suspend fun estimate(input: InputRef, target: FileFormat, options: ConversionOptions) =
            Estimate(options.maxBytes ?: 5, losesQuality = target == FileFormat.Jpeg)

        override fun convert(request: ConvertRequest): Flow<EngineEvent> = emptyFlow()
    }

    private val cache = object : CapabilityCache {
        var stored: Set<Capability>? = null
        override suspend fun load() = stored
        override suspend fun save(capabilities: Set<Capability>) {
            stored = capabilities
        }
    }

    private val planner = ConversionPlanner(listOf(converter), cache)

    @Test
    fun `the phone is checked once, and not again after the app starts anew`() = runTest {
        List(3) { async { planner.capabilities() } }.awaitAll()
        assertEquals(1, converter.checks)
        assertEquals(converter.capabilities(), ConversionPlanner(listOf(converter), cache).capabilities())
        assertEquals("One is this test's own", 2, converter.checks)
    }

    @Test
    fun `an update of Android has the phone checked again`() = runTest {
        planner.capabilities()
        cache.stored = null
        ConversionPlanner(listOf(converter), cache).capabilities()
        assertEquals(2, converter.checks)
    }

    @Test
    fun `different files are offered what all of them can become`() = runTest {
        assertEquals(
            Offer.Targets(listOf(FileFormat.Jpeg, FileFormat.WebP, FileFormat.Mp4)),
            planner.offer(listOf(FileFormat.Gif, FileFormat.Gif))
        )
        assertEquals(
            Offer.Targets(listOf(FileFormat.Jpeg, FileFormat.WebP)),
            planner.offer(listOf(FileFormat.Gif, FileFormat.Heic))
        )
    }

    @Test
    fun `one photo alone is not offered as a GIF, and several are`() = runTest {
        val moving = object : Converter by converter {
            override val id = EngineId.Ffmpeg
            override suspend fun capabilities() = setOf(Capability(id, FileFormat.Gif, photos + FileFormat.Mp4))
        }
        val planner = ConversionPlanner(listOf(converter, moving), cache)
        val alone = listOf(FileFormat.Jpeg, FileFormat.WebP)
        assertEquals(Offer.Targets(alone), planner.offer(listOf(FileFormat.Heic)))
        assertEquals(Offer.Targets(alone + FileFormat.Gif), planner.offer(listOf(FileFormat.Heic), files = 2))
        assertEquals("A video moves", Offer.Targets(listOf(FileFormat.Gif)), planner.offer(listOf(FileFormat.Mp4)))
    }

    @Test
    fun `a format no engine reads is named`() = runTest {
        assertEquals(
            Offer.Unreadable(listOf(FileFormat.Pdf, FileFormat.Mp3)),
            planner.offer(listOf(FileFormat.Jpeg, FileFormat.Pdf, FileFormat.Mp3))
        )
    }

    @Test
    fun `an engine is found only for what the phone can do`() = runTest {
        assertEquals(listOf(converter), planner.convertersFor(FileFormat.Heic, FileFormat.WebP))
        assertEquals(emptyList<Converter>(), planner.convertersFor(FileFormat.Heic, FileFormat.Mp4))
        assertEquals(emptyList<Converter>(), planner.convertersFor(FileFormat.Heic, FileFormat.Avif))
        assertEquals(MediaInfo(4, 3), planner.probe(InputRef(Uri.EMPTY, FileFormat.Gif)))
        assertNull(planner.probe(InputRef(Uri.EMPTY, FileFormat.Pdf)))
        assertEquals(
            listOf(VideoCodec.H264, VideoCodec.Hevc),
            planner.videoCodecs(listOf(FileFormat.Gif), FileFormat.Mp4)
        )
        assertEquals(emptyList<VideoCodec>(), planner.videoCodecs(photos, FileFormat.Jpeg))
        assertEquals("A HEIC photo is no video", emptyList<VideoCodec>(), planner.videoCodecs(photos, FileFormat.Mp4))
        val gif = InputRef(Uri.EMPTY, FileFormat.Gif)
        val options = ConversionOptions(maxBytes = 20_000)
        assertEquals(Estimate(20_000, losesQuality = true), planner.estimate(gif, FileFormat.Jpeg, options))
        assertNull("Nothing makes it", planner.estimate(gif, FileFormat.Avif, options))
    }

    private class Engine(
        override val id: EngineId,
        private val route: Route,
        private val kept: Kept,
        private val info: MediaInfo?,
        private val videoCodecs: Set<VideoCodec>
    ) : Converter {
        override suspend fun capabilities() = setOf(
            Capability(id, FileFormat.M4a, setOf(FileFormat.Mp3, FileFormat.Mp4), route, kept = kept),
            Capability(id, FileFormat.Mp4, setOf(FileFormat.Mp4), route, videoCodecs)
        )

        override suspend fun probe(input: InputRef) = info
        override fun convert(request: ConvertRequest): Flow<EngineEvent> = emptyFlow()
    }

    private val phone = Engine(
        EngineId.Media,
        Route.PhoneCodec,
        Kept.Nothing,
        MediaInfo(0, 0, hasSound = true),
        setOf(VideoCodec.H264, VideoCodec.Hevc)
    )
    private val own =
        Engine(EngineId.Ffmpeg, Route.OwnCodec, Kept.TitleAndCover, MediaInfo(640, 480), setOf(VideoCodec.H264))

    @Test
    fun `a song goes to the engine that keeps its title, and a video to the cheapest`() = runTest {
        val planner = ConversionPlanner(
            listOf(phone, own),
            object : CapabilityCache {
                override suspend fun load() = null
                override suspend fun save(capabilities: Set<Capability>) = Unit
            }
        )
        assertEquals(listOf(own, phone), planner.convertersFor(FileFormat.Mp3, FileFormat.M4a))
        assertEquals(listOf(phone, own), planner.convertersFor(FileFormat.Mp4, FileFormat.M4a))
        val joining = planner.convertersFor(FileFormat.Mp4, FileFormat.Mp4, joined = true)
        assertEquals("None of them joins", emptyList<Converter>(), joining)
        assertEquals(Kept.TitleAndCover, planner.kept(listOf(FileFormat.Mp3), FileFormat.M4a))
        assertEquals(Kept.Nothing, planner.kept(listOf(FileFormat.Mp3, FileFormat.Mp4), FileFormat.M4a))
        assertEquals(
            listOf(VideoCodec.H264, VideoCodec.Hevc),
            planner.videoCodecs(listOf(FileFormat.Mp4), FileFormat.Mp4)
        )
        assertEquals(
            "The phone sees no picture, the other engine does",
            MediaInfo(640, 480),
            planner.probe(InputRef(Uri.EMPTY, FileFormat.Mp4))
        )
    }

    @Test
    fun `a file that breaks the look into it does not close the app`() = runTest {
        val broken = object : Converter by converter {
            override suspend fun probe(input: InputRef): MediaInfo = error("Broken")
            override suspend fun estimate(input: InputRef, target: FileFormat, options: ConversionOptions): Estimate =
                throw StackOverflowError()
        }
        val planner = ConversionPlanner(listOf(broken), cache)
        val input = InputRef(Uri.EMPTY, FileFormat.Heic)
        assertNull(planner.probe(input))
        assertNull(planner.estimate(input, FileFormat.Jpeg, ConversionOptions()))
    }
}
