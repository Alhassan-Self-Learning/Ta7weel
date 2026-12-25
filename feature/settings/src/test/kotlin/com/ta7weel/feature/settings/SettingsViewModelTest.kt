package com.ta7weel.feature.settings

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.database.HistoryDatabase
import com.ta7weel.core.files.CrashReports
import com.ta7weel.core.files.Publisher
import com.ta7weel.core.files.StagingArea
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.FolderProblem
import com.ta7weel.core.settings.LinkHistory
import com.ta7weel.core.settings.SettingsStore
import com.ta7weel.testing.SampleFiles
import com.ta7weel.testing.StorageApp
import java.io.File
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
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
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class SettingsViewModelTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.IO + Job())
    private val store = SettingsStore(context, scope)
    private val database = HistoryDatabase.open(context)
    private val staging = StagingArea(context)
    private val model by lazy { SettingsViewModel(store, Publisher(context), staging, CrashReports(context), database) }
    private val folder: Uri = StorageApp.folder
    private lateinit var storage: StorageApp

    @Before
    fun prepare() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        storage = StorageApp.install(temporary.newFolder("Converted"))
    }

    @After
    fun close() {
        scope.cancel()
        database.close()
        Dispatchers.resetMain()
    }

    private fun waitFor(condition: (SettingsUiState) -> Boolean) =
        runBlocking { withTimeout(10.seconds) { model.state.first(condition) } }

    private fun stored() = runBlocking { store.settings.first() }

    private fun keepsAccess() = context.contentResolver.persistedUriPermissions.any { it.uri == folder }

    @Test
    fun aChosenFolderIsUsedAtOnceAndCanBeGivenBack() {
        model.saveTo(folder)
        assertEquals(ChosenFolder("Converted"), waitFor { it.folder != null }.folder)
        assertEquals(folder.toString() to true, stored().saveFolder to keepsAccess())
        model.saveTo(null)
        waitFor { it.folder == null }
        assertEquals(null, stored().saveFolder)
        runBlocking { withTimeout(10.seconds) { while (keepsAccess()) kotlinx.coroutines.delay(10) } }
    }

    @Test
    fun aFolderThatHoldsFilesOfTheLibraryStaysReachable() {
        val file = SampleFiles.file("a", "a.jpg", FileFormat.Png, 1, 0).copy(uri = "$folder/document/a.jpg")
        runBlocking { database.outputs().insert(file) }
        model.saveTo(folder)
        waitFor { it.folder != null }
        model.saveTo(null)
        waitFor { it.folder == null }
        // Everything after the change of the settings has run when the next change has.
        model.keepLocation(true)
        waitFor { it.keepLocation }
        assertEquals(true, keepsAccess())
    }

    @Test
    fun aFolderNobodyCanSaveToIsNotTaken() {
        storage.readOnly = true
        model.saveTo(folder)
        assertEquals(FolderProblem.ReadOnly, waitFor { it.refused != null }.refused)
        assertEquals(null, stored().saveFolder)
        model.look()
        assertEquals("The next visit starts clean", null, waitFor { it.refused == null }.refused)
    }

    @Test
    fun aFolderThatWasTakenAwayIsReportedOnTheNextLook() {
        model.saveTo(folder)
        waitFor { it.folder == ChosenFolder("Converted") }
        Publisher(context).releaseAccess(folder)
        model.look()
        assertEquals(FolderProblem.AccessLost, waitFor { it.folder?.problem != null }.folder?.problem)
    }

    @Test
    fun theStorageInUseIsCounted() {
        runBlocking {
            database.outputs().insert(SampleFiles.file("a", "a.jpg", null, 1_000, 0))
            database.outputs().insert(SampleFiles.file("b", "b.jpg", null, 500, 0))
            database.outputs().insert(SampleFiles.file("c", "c.jpg", null, 9_000, 0).copy(missing = true))
        }
        File(staging.folder("job").directory, "half").writeBytes(ByteArray(300))
        val state = waitFor { it.files > 0 }
        assertEquals(Triple(2, 1_500L, 300L), Triple(state.files, state.fileBytes, state.unfinishedBytes))
    }

    @Test
    fun theOthersAreKept() {
        model.change(DownloadSettings(wifiOnly = true, parallel = 4, LinkHistory.Off, updateDownloader = false))
        model.keepLocation(true)
        val state = waitFor { it.keepLocation }
        assertEquals(
            DownloadSettings(wifiOnly = true, parallel = 4, LinkHistory.Off, updateDownloader = false),
            state.downloads
        )
    }
}
