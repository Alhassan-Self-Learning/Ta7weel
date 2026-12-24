package com.ta7weel.feature.intake

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.testing.WorkManagerTestInitHelper
import com.ta7weel.core.database.HistoryDatabase
import com.ta7weel.core.files.InputReader
import com.ta7weel.core.files.Publisher
import com.ta7weel.core.files.StagingArea
import com.ta7weel.core.jobs.JobEnvironment
import com.ta7weel.core.jobs.JobSettings
import com.ta7weel.core.jobs.JobSystem
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.JobKind
import com.ta7weel.core.settings.SettingsStore
import com.ta7weel.engine.api.Capability
import com.ta7weel.engine.api.CapabilityCache
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.ConversionPlanner
import com.ta7weel.engine.api.EngineId
import com.ta7weel.source.api.Link
import com.ta7weel.testing.NoNetworkRule
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** What is offered for a link before its site is contacted. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class DownloadViewModelTest {
    @get:Rule
    val noNetwork = NoNetworkRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val history = HistoryDatabase.open(context)
    private val work = SupervisorJob()
    private val scope = CoroutineScope(Dispatchers.IO + work)
    private val settings = SettingsStore(context, scope)
    private val photos = setOf(FileFormat.Heic, FileFormat.Jpeg)
    private val planner = ConversionPlanner(
        emptyList(),
        object : CapabilityCache {
            override suspend fun load() = photos.map { Capability(EngineId.Image, it, photos) }.toSet()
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
        },
        scope = scope
    )
    private val model by lazy { DownloadViewModel(DownloadStarter(jobs, context), planner, settings) }
    private val link = checkNotNull(Link.parse("https://files.example.org/IMG_1.heic"))

    @Before
    fun prepare() {
        // The job system uses it in the background. Without it, the test that runs next would fail.
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun close() {
        // What still runs would miss the history, and the test that runs next would fail for it.
        runBlocking { work.cancelAndJoin() }
        history.close()
        Dispatchers.resetMain()
    }

    private fun start(isPrivate: Boolean, target: FileFormat?) = runBlocking {
        model.start(link, "IMG_1.heic", isPrivate, target)
        withTimeout(10.seconds) { model.started.first { it != null } }
        history.jobs().observeAll().first().associateBy { it.kind }
    }

    @Test
    fun onlyWhatTheNameTellsIsOffered() = runBlocking {
        assertEquals(listOf(FileFormat.Jpeg), model.targetsFor("IMG_1.heic"))
        assertEquals("No engine reads it", emptyList<FileFormat>(), model.targetsFor("talk.mp4"))
        assertEquals("The link hides it", emptyList<FileFormat>(), model.targetsFor("get"))
    }

    @Test
    fun aTargetMakesOneJobOfTwoHalves() {
        runBlocking { settings.update { it.copy(keepLocation = true) } }
        val halves = start(isPrivate = true, FileFormat.Jpeg)
        val download = halves.getValue(JobKind.Download)
        val conversion = halves.getValue(JobKind.Conversion)
        assertEquals(download.id, conversion.follows)
        assertEquals(FileFormat.Heic to FileFormat.Jpeg, conversion.sourceFormat to conversion.targetFormat)
        assertEquals("What the settings say", true, ConversionOptions.fromJson(conversion.options)?.keepLocation)
        assertEquals("A private download leaves no trace", true to true, download.isPrivate to conversion.isPrivate)
    }

    @Test
    fun withoutATargetItIsJustADownload() {
        assertEquals(setOf(JobKind.Download), start(isPrivate = false, target = null).keys)
    }
}
