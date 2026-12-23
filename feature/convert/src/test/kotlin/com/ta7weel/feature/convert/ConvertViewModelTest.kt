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
import com.ta7weel.engine.api.InputRef
import com.ta7weel.engine.api.MediaInfo
import com.ta7weel.engine.api.Quality
import com.ta7weel.engine.api.Turn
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

    private val planner = ConversionPlanner(
        listOf(converter),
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
        assertEquals(Choices.Unsupported(listOf(FileFormat.Mp4)), look(FileFormat.Mp4))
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
