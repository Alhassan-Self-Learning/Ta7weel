package com.ta7weel.feature.library

import android.content.Context
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.database.HistoryDatabase
import com.ta7weel.core.database.JobEntity
import com.ta7weel.core.database.OutputEntity
import com.ta7weel.core.files.Publisher
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.JobKind
import com.ta7weel.engine.api.Capability
import com.ta7weel.engine.api.CapabilityCache
import com.ta7weel.engine.api.ConversionPlanner
import com.ta7weel.testing.MediaStorage
import com.ta7weel.testing.SampleFiles
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class LibraryViewModelTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val database = HistoryDatabase.open(context)
    private val outputs = database.outputs()
    private val media = MediaStorage.install()
    private val watching = CoroutineScope(Dispatchers.Default)
    private val savedState = SavedStateHandle()
    private val planner = ConversionPlanner(
        emptyList(),
        object : CapabilityCache {
            override suspend fun load() = emptySet<Capability>()
            override suspend fun save(capabilities: Set<Capability>) = Unit
        }
    )
    private val model by lazy { LibraryViewModel(database, Publisher(context), planner, savedState, context) }

    @Before
    fun prepare() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun close() {
        watching.cancel()
        database.close()
        Dispatchers.resetMain()
    }

    private fun add(id: Long, name: String, isOwn: Boolean = true) = runBlocking {
        val file = File(context.cacheDir, "$id").apply { writeText(name) }
        media.entries[id] = MediaStorage.Entry(name, file, isOwn)
        val entry = SampleFiles.file("$id", name, FileFormat.Png, 1, savedAt = id)
            .copy(uri = "content://media/external_primary/images/media/$id")
        entry.also { outputs.insert(it) }
    }

    /** What is on the screen as soon as [condition] is true. */
    private fun shown(condition: (LibraryUiState.Ready) -> Boolean = { true }): LibraryUiState.Ready = runBlocking {
        withTimeout(10.seconds) { model.state.first { it is LibraryUiState.Ready && condition(it) } }
            as LibraryUiState.Ready
    }

    private fun names(state: LibraryUiState.Ready) = state.files.map { it.name }

    private fun library() = runBlocking { outputs.observeAll().first() }

    private fun nextMessage() = runBlocking { withTimeout(10.seconds) { model.messages.first() } }

    @Test
    fun oneSpellingOfAnArabicNameFindsTheOthers() {
        add(1, "إجازة العائلة.png")
        add(2, "اجازه.png")
        add(3, "Holiday.png")
        listOf("أجازة", "اجازه", "آجازة", "اِجازة").forEach { typed ->
            model.show(LibraryView(search = typed))
            assertEquals(
                typed,
                listOf("اجازه.png", "إجازة العائلة.png"),
                names(
                    shown {
                        it.view.search == typed &&
                            it.files.size < 3
                    }
                )
            )
        }
        model.show(LibraryView(search = "HOLI"))
        assertEquals(listOf("Holiday.png"), names(shown { it.view.search == "HOLI" && it.files.size == 1 }))
        model.show(LibraryView())
        shown { it.files.size == 3 }
    }

    @Test
    fun filesDeletedInAnotherAppAreMarkedAndCanBeRemoved() {
        val gone = add(1, "gone.png")
        add(2, "there.png")
        val returned = add(3, "returned.png")
        runBlocking { outputs.setMissing(returned.id, true) }
        media.entries.remove(1)
        model.check()
        val state = shown { state -> state.files.any { it.missing && it.id == gone.id } }
        assertEquals(listOf("gone.png"), state.files.filter { it.missing }.map { it.name })
        model.removeFromList(state.files.filter { it.missing })
        assertEquals(listOf("returned.png", "there.png"), names(shown { it.files.size == 2 }))
    }

    @Test
    fun aFileDeletedWhileTheFirstLookIsRunningIsFoundByTheNext() {
        val gone = add(1, "gone.png")
        val looked = CountDownLatch(1)
        val goOn = CountDownLatch(1)
        media.afterQuery = {
            looked.countDown()
            goOn.await(10, TimeUnit.SECONDS)
        }
        model.check()
        assertTrue(looked.await(10, TimeUnit.SECONDS))
        media.afterQuery = {}
        media.entries.remove(1)
        model.check()
        goOn.countDown()
        shown { state -> state.files.any { it.missing && it.id == gone.id } }
    }

    @Test
    fun deletingRemovesTheFileAndItsEntry() {
        val file = add(1, "a.png")
        add(2, "b.png")
        model.tick(setOf("1"))
        model.delete(listOf(file))
        assertEquals(LibraryMessage.Deleted(1), nextMessage())
        assertEquals(setOf(2L) to listOf("b.png"), media.entries.keys to library().map { it.name })
        assertEquals(null, shown { it.files.size == 1 }.ticked)
    }

    @Test
    fun whatAndroidRefusesToDeleteCanStillLeaveTheList() {
        val file = add(1, "a.png", isOwn = false)
        val document = SampleFiles.file("d", "b.png", null, 1, 0)
            .copy(uri = "content://org.example.gone/tree/x/document/x%2Fb.png")
        runBlocking { outputs.insert(document) }
        model.delete(listOf(document))
        val asked = runBlocking { withTimeout(10.seconds) { model.request.first { it != null } } }
        assertEquals(LibraryRequest.RemoveAnyway(listOf(document)), asked)
        assertEquals("Nothing disappears by itself", 2, library().size)
        model.removeFromList(listOf(document))
        assertEquals(listOf(file.name), names(shown { it.files.size == 1 }))
    }

    @Test
    fun aRenamedFileIsFoundUnderItsNewName() {
        val file = add(1, "IMG_1.png")
        model.rename(file, "أول يوم")
        model.show(LibraryView(search = "اول"))
        val renamed = shown { it.files.size == 1 }.files.single()
        assertEquals("أول يوم.png", renamed.name)
        assertEquals("أول يوم.png", media.entries.getValue(1).name)
    }

    @Test
    fun renamingAFileThatIsGoneSaysSo() {
        val file = add(1, "a.png")
        media.entries.remove(1)
        model.rename(file, "b")
        assertEquals(LibraryMessage.Gone, nextMessage())
        assertTrue(library().single().missing)
    }

    @Test
    fun aFolderWithoutAccessChangesNothing() {
        val file = add(1, "a.png")
        model.move(listOf(file), Uri.parse("content://org.example/tree/none"))
        assertTrue(nextMessage() is LibraryMessage.BadFolder)
        assertEquals(file, library().single())
    }

    @Test
    fun theChoicesSurviveARestartOfTheScreen() {
        model.show(LibraryView(LibraryFilter.Audio, LibrarySort.Name, "a"))
        val again = LibraryViewModel(database, Publisher(context), planner, savedState, context)
        val view = runBlocking { (again.state.first { it is LibraryUiState.Ready } as LibraryUiState.Ready).view }
        assertEquals(LibraryView(LibraryFilter.Audio, LibrarySort.Name, "a"), view)
    }

    @Test
    fun theLibraryIsTheSameAfterTheHistoryWasCleared() {
        add(1, "a.png")
        runBlocking {
            database.jobs().insert(
                listOf(JobEntity("job", kind = JobKind.Conversion, inputName = "a", options = "{}", createdAt = 0))
            )
            outputs.insert(library().single().copy(id = "2", jobId = "job"))
            database.jobs().delete("job")
        }
        assertEquals(2, shown { it.files.size == 2 }.files.size)
    }

    /** The whole way from the database to what is drawn. The limit is generous, because build machines are slow. */
    @Test
    fun fiveThousandFilesAreReadyInAMoment() {
        val files = List(5_000) {
            SampleFiles.file("$it", "photo $it.png", FileFormat.Heic, 1L + it, it * 9_000_000L)
        }
        runBlocking { outputs.insertAll(files) }
        val seen = CopyOnWriteArrayList<List<OutputEntity>>()
        // Unconfined, so that no state is skipped.
        watching.launch(Dispatchers.Unconfined) {
            model.state.collect { if (it is LibraryUiState.Ready) seen += it.files }
        }
        assertEquals(files.asReversed(), shown { it.files.size == 5_000 }.files)
        assertEquals("The newest are there before the others", files.asReversed().take(60), seen.first())
        val search = measureTime {
            model.show(LibraryView(search = "photo 4999"))
            shown { it.files.size == 1 }
        }
        val sort = measureTime {
            model.show(LibraryView(sort = LibrarySort.Largest))
            shown { it.files.size == 5_000 && it.view.sort == LibrarySort.Largest }
        }
        println("Ta7weelTiming library search $search, sort $sort")
        assertTrue("Searching took $search, sorting $sort", maxOf(search, sort) < 2.seconds)
    }
}
