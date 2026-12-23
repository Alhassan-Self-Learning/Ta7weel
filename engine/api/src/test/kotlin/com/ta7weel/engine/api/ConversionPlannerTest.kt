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
import org.junit.Assert.assertSame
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
    fun `a format no engine reads is named`() = runTest {
        assertEquals(
            Offer.Unreadable(listOf(FileFormat.Pdf, FileFormat.Mp3)),
            planner.offer(listOf(FileFormat.Jpeg, FileFormat.Pdf, FileFormat.Mp3))
        )
    }

    @Test
    fun `an engine is found only for what the phone can do`() = runTest {
        assertSame(converter, planner.converterFor(FileFormat.Heic, FileFormat.WebP))
        assertNull(planner.converterFor(FileFormat.Heic, FileFormat.Mp4))
        assertNull(planner.converterFor(FileFormat.Heic, FileFormat.Avif))
        assertEquals(MediaInfo(4, 3), planner.probe(InputRef(Uri.EMPTY, FileFormat.Gif)))
        assertNull(planner.probe(InputRef(Uri.EMPTY, FileFormat.Pdf)))
        assertEquals(listOf(VideoCodec.H264, VideoCodec.Hevc), planner.videoCodecs(FileFormat.Mp4))
        assertEquals(emptyList<VideoCodec>(), planner.videoCodecs(FileFormat.Jpeg))
        val gif = InputRef(Uri.EMPTY, FileFormat.Gif)
        val options = ConversionOptions(maxBytes = 20_000)
        assertEquals(Estimate(20_000, losesQuality = true), planner.estimate(gif, FileFormat.Jpeg, options))
        assertNull("Nothing makes it", planner.estimate(gif, FileFormat.Avif, options))
    }
}
