package com.ta7weel.feature.convert

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.ta7weel.core.database.HistoryDatabase
import com.ta7weel.core.database.PresetDatabase
import com.ta7weel.core.files.InputFile
import com.ta7weel.core.files.InputReader
import com.ta7weel.core.files.Publisher
import com.ta7weel.core.files.StagingArea
import com.ta7weel.core.jobs.JobEnvironment
import com.ta7weel.core.jobs.JobSettings
import com.ta7weel.core.jobs.JobSystem
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.MediaKind
import com.ta7weel.core.settings.SettingsStore
import com.ta7weel.engine.api.Capability
import com.ta7weel.engine.api.CapabilityCache
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.ConversionPlanner
import com.ta7weel.engine.api.ConvertRequest
import com.ta7weel.engine.api.Converter
import com.ta7weel.engine.api.EngineEvent
import com.ta7weel.engine.api.EngineId
import com.ta7weel.engine.api.Estimate
import com.ta7weel.engine.api.InputRef
import com.ta7weel.engine.api.MediaInfo
import com.ta7weel.engine.api.Quality
import com.ta7weel.engine.api.Trim
import com.ta7weel.engine.api.Turn
import com.ta7weel.engine.api.VideoCodec
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What the sheet offers, and what it starts with. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ConvertViewModelTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val history = HistoryDatabase.open(context)
    private val presetDatabase = PresetDatabase.open(context)
    private val presets = PresetStore(presetDatabase)
    private val scope = CoroutineScope(Dispatchers.IO + Job())
    private val settings = SettingsStore(context, scope)
    private val checked = CompletableDeferred<Unit>()
    private val video = MediaInfo(1920, 1080, durationMs = 90_000, canTrim = true, hasSound = true)

    private val converter = object : Converter {
        override val id = EngineId.Image

        override suspend fun capabilities(): Set<Capability> {
            checked.await()
            val sources = setOf(FileFormat.Jpeg, FileFormat.Heic, FileFormat.Gif)
            // A phone that cannot write HEIC.
            return listOf(FileFormat.Png, FileFormat.WebP, FileFormat.Jpeg)
                .map { Capability(id, it, sources) }.toSet()
        }

        override suspend fun probe(input: InputRef) = MediaInfo(1, 1, moving = input.format == FileFormat.Gif)
        override fun convert(request: ConvertRequest): Flow<EngineEvent> = emptyFlow()
    }

    /** What each file holds, by its address. */
    private val media = mutableMapOf<Uri, MediaInfo>()
    private val estimated = mutableListOf<Selection>()

    private val mediaConverter = object : Converter {
        override val id = EngineId.Media

        override suspend fun capabilities(): Set<Capability> {
            val videos = setOf(FileFormat.Mp4, FileFormat.Mkv, FileFormat.Mov)
            return setOf(
                Capability(id, FileFormat.Wav, videos + FileFormat.Opus),
                Capability(id, FileFormat.M4a, videos + FileFormat.Opus),
                Capability(id, FileFormat.Mp4, videos, videoCodecs = setOf(VideoCodec.H264))
            )
        }

        override suspend fun probe(input: InputRef) = media[input.uri]

        override suspend fun estimate(input: InputRef, target: FileFormat, options: ConversionOptions): Estimate? {
            estimated += Selection(target, options)
            return media[input.uri]?.let { Estimate(it.durationMs ?: 0, losesQuality = options.shortestSide != null) }
        }

        override fun convert(request: ConvertRequest): Flow<EngineEvent> = emptyFlow()
    }

    private val planner = ConversionPlanner(
        listOf(converter, mediaConverter),
        object : CapabilityCache {
            override suspend fun load(): Set<Capability>? = null
            override suspend fun save(capabilities: Set<Capability>) = Unit
        }
    )

    private val jobs = JobSystem.create(
        context = context,
        database = history,
        staging = StagingArea(context),
        publisher = Publisher(context),
        inputs = InputReader(context),
        works = emptySet(),
        environment = object : JobEnvironment {
            override val settings = flowOf(JobSettings())
            override fun localizedContext() = context
            override fun formatCount(value: Int) = "$value"
            override fun formatPercent(value: Int) = "$value"
            override fun openActivity() = Intent()
        }
    )

    private val model by lazy { ConvertViewModel(jobs, planner, presets, settings) }

    @Before
    fun prepare() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun close() {
        scope.cancel()
        history.close()
        presetDatabase.close()
        Dispatchers.resetMain()
    }

    private fun files(vararg formats: FileFormat) =
        formats.map { InputFile(Uri.EMPTY, "a", 1, it) { error("Nothing is read here") } }

    private fun mediaFile(format: FileFormat, info: MediaInfo?): InputFile {
        val address = Uri.parse("content://media/${media.size}")
        info?.let { media[address] = it }
        return InputFile(address, "a", 1, format) { error("Nothing is read here") }
    }

    private suspend fun lookAt(vararg files: InputFile, preset: String? = null): Choices.Ready {
        checked.complete(Unit)
        model.look(files.toList(), preset)
        return ready { it.estimate != null }
    }

    private suspend fun ready(condition: (Choices.Ready) -> Boolean) = withTimeout(10_000) {
        model.choices.first { it is Choices.Ready && condition(it) } as Choices.Ready
    }

    private suspend fun look(vararg formats: FileFormat, preset: String? = null): Choices {
        checked.complete(Unit)
        model.look(files(*formats), preset)
        return withTimeout(10_000) { model.choices.first { it != Choices.Loading } }
    }

    private suspend fun lookReady(vararg formats: FileFormat, preset: String? = null) =
        look(*formats, preset = preset) as Choices.Ready

    @Test
    fun `nothing is offered before the phone has been checked`() = runBlocking {
        model.look(files(FileFormat.Heic), null)
        assertEquals(Choices.Loading, model.choices.value)
        assertEquals(
            listOf(FileFormat.Jpeg, FileFormat.WebP, FileFormat.Png),
            lookReady(FileFormat.Heic).targets
        )
    }

    @Test
    fun `the first suggestion is a new format, and the same one stays possible`() = runBlocking {
        assertEquals(Selection(FileFormat.Jpeg, ConversionOptions()), lookReady(FileFormat.Heic).selection)
        val photos = lookReady(FileFormat.Jpeg)
        assertEquals(FileFormat.WebP, photos.selection.target)
        assertTrue(FileFormat.Jpeg in photos.targets)
    }

    @Test
    fun `files that do not go together, or that nothing reads, get a message of their own`() = runBlocking {
        assertEquals(Choices.Mixed, look(FileFormat.Jpeg, FileFormat.Mp4))
        assertEquals(Choices.Unsupported(listOf(FileFormat.Avi)), look(FileFormat.Avi))
        assertEquals(Choices.Unsupported(listOf(FileFormat.Tiff)), look(FileFormat.Jpeg, FileFormat.Tiff))
    }

    @Test
    fun `a moving picture is noticed`() = runBlocking {
        look(FileFormat.Jpeg, FileFormat.Gif)
        val ready = withTimeout(10_000) { model.choices.first { (it as Choices.Ready).moving } } as Choices.Ready
        assertEquals("New for one of the two", FileFormat.Jpeg, ready.selection.target)
    }

    @Test
    fun `the last choice comes back without the place and the turning`() = runBlocking {
        val options =
            ConversionOptions(Quality.Small, 1600, 500_000, Turn.Left, keepLocation = true, keepDetails = true)
        presets.rememberChoice(MediaKind.Image, Selection(FileFormat.Png, options))
        assertEquals(
            Selection(FileFormat.Png, options.copy(turn = Turn.None, keepLocation = false)),
            lookReady(FileFormat.Heic).selection
        )
        assertTrue("It is not a preset", presets.presets.first().all { it in PresetStore.builtIn })
    }

    @Test
    fun `the setting decides about the place`() = runBlocking {
        settings.update { it.copy(keepLocation = true) }
        assertTrue(lookReady(FileFormat.Heic).selection.options.keepLocation)
    }

    @Test
    fun `a preset is used as it is, until something is changed`() = runBlocking {
        val small = PresetStore.builtIn.first { it.selection.options.longestSide != null }
        val ready = lookReady(FileFormat.Jpeg, preset = small.id)
        assertEquals(small.selection, ready.selection)
        assertEquals(small, ready.preset)
        model.choose(ready.selection.copy(target = FileFormat.Png))
        assertNull((model.choices.value as Choices.Ready).preset)
    }

    @Test
    fun `a video starts with MP4 when it is something new, and says how large it gets`() = runBlocking {
        val ready = lookAt(mediaFile(FileFormat.Mkv, video))
        assertEquals(listOf(FileFormat.Mp4, FileFormat.M4a, FileFormat.Wav), ready.targets)
        assertEquals(FileFormat.Mp4, ready.selection.target)
        assertEquals(video, ready.media)
        assertEquals(listOf(VideoCodec.H264), ready.videoCodecs)
        assertEquals(Estimate(90_000, losesQuality = false), ready.estimate)
        model.choose(ready.selection.copy(options = ConversionOptions(shortestSide = 720)))
        assertEquals(Estimate(90_000, losesQuality = true), ready { it.estimate != null }.estimate)
    }

    @Test
    fun `an MP4 can stay an MP4, to be made smaller or cut`() = runBlocking {
        val ready = lookAt(mediaFile(FileFormat.Mp4, video))
        assertEquals(FileFormat.M4a, ready.selection.target)
        assertTrue(FileFormat.Mp4 in ready.targets)
    }

    @Test
    fun `no sound is offered from a silent video, and no video without a picture`() = runBlocking {
        assertEquals(listOf(FileFormat.Mp4), lookAt(mediaFile(FileFormat.Mkv, video.copy(hasSound = false))).targets)
        val onlySound = video.copy(width = 0, height = 0)
        assertEquals(listOf(FileFormat.M4a, FileFormat.Wav), lookAt(mediaFile(FileFormat.Mp4, onlySound)).targets)
    }

    @Test
    fun `several videos are added up, and nothing is said about one of them`() = runBlocking {
        val hdr = video.copy(durationMs = 5_000, hdr = true)
        val ready = lookAt(mediaFile(FileFormat.Mkv, video), mediaFile(FileFormat.Mov, hdr))
        assertEquals(95_000L, ready.estimate?.bytes)
        assertNull(ready.media)
        assertTrue(ready.hdr)
    }

    @Test
    fun `a file that cannot be looked into gets no estimate and no wrong promise`() = runBlocking {
        checked.complete(Unit)
        model.look(listOf(mediaFile(FileFormat.Mkv, null)), null)
        val ready = ready { true }
        assertEquals(3, ready.targets.size)
        assertNull(ready.media)
        assertNull(ready.estimate)
    }

    @Test
    fun `the part that was cut out and the silence are not kept for the next video`() = runBlocking {
        val options = ConversionOptions(shortestSide = 720, mute = true, trim = Trim(5_000, 9_000))
        presets.rememberChoice(MediaKind.Video, Selection(FileFormat.Mp4, options))
        val ready = lookAt(mediaFile(FileFormat.Mkv, video))
        assertEquals(Selection(FileFormat.Mp4, ConversionOptions(shortestSide = 720)), ready.selection)
        val preset = PresetStore.builtIn.first { it.id == "videos-720p" }
        val cut = Selection(preset.selection.target, preset.selection.options.copy(trim = Trim(1_000)))
        lookAt(mediaFile(FileFormat.Mkv, video), preset = preset.id)
        model.choose(cut)
        assertEquals("Cutting does not change the preset", preset, ready { it.selection == cut }.preset)
        model.savePreset("Mine")
        val saved = withTimeout(10_000) { presets.presets.first { it.size > PresetStore.builtIn.size } }.first()
        assertNull(saved.selection.options.trim)
    }

    @Test
    fun `sound is estimated without what was chosen for the video`() = runBlocking {
        lookAt(mediaFile(FileFormat.Mkv, video))
        val options = ConversionOptions(Quality.Small, maxBytes = 16_000_000, mute = true, trim = Trim(1_000))
        model.choose(Selection(FileFormat.M4a, options))
        ready { it.selection.target == FileFormat.M4a && it.estimate != null }
        assertEquals(
            Selection(FileFormat.M4a, ConversionOptions(Quality.Small, trim = Trim(1_000))),
            estimated.last()
        )
    }

    @Test
    fun `a preset can be saved, used and deleted`() = runBlocking {
        lookReady(FileFormat.Heic)
        val selection = Selection(FileFormat.WebP, ConversionOptions(maxBytes = 200_000))
        model.choose(selection)
        model.savePreset("  For the blog ")
        val saved = withTimeout(10_000) { presets.presets.first { it.size > PresetStore.builtIn.size } }.first()
        assertEquals("For the blog" to selection, saved.name to saved.selection)
        withTimeout(10_000) { model.choices.first { (it as Choices.Ready).preset == saved } }
        presets.markUsed(PresetStore.builtIn.last())
        assertEquals(PresetStore.builtIn.last(), presets.presets.first().first())
        assertNotNull(presets.find(saved.id))
        model.deletePreset()
        withTimeout(10_000) { presets.presets.first { it.size == PresetStore.builtIn.size } }
        assertNull(
            withTimeout(10_000) {
                model.choices.first { (it as Choices.Ready).preset == null } as Choices.Ready
            }.preset
        )
    }
}
