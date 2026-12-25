package com.ta7weel.feature.settings

import android.net.Uri
import android.util.Log
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ta7weel.core.database.HistoryDatabase
import com.ta7weel.core.files.CrashReports
import com.ta7weel.core.files.Publisher
import com.ta7weel.core.files.SavedFiles
import com.ta7weel.core.files.StagingArea
import com.ta7weel.core.model.FolderProblem
import com.ta7weel.core.settings.AppSettings
import com.ta7weel.core.settings.SettingsStore
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Reads and changes the settings that the job system and the screens use. Each change counts at once. */
@HiltViewModel
internal class SettingsViewModel @Inject constructor(
    private val store: SettingsStore,
    private val publisher: Publisher,
    private val staging: StagingArea,
    private val crashes: CrashReports,
    database: HistoryDatabase
) : ViewModel() {
    private val outputs = database.outputs()

    /** Counts the times the screen came to view. The folder and the free space can change while it is away. */
    private val looks = MutableStateFlow(0)
    private val refused = MutableStateFlow<FolderProblem?>(null)

    private val folder: Flow<ChosenFolder?> =
        combine(store.settings.map { it.saveFolder }.distinctUntilChanged(), looks) { address, _ ->
            address?.toUri()?.let { ChosenFolder(publisher.nameOf(it), publisher.findProblem(it)) }
        }

    /** The bytes of unfinished work, and whether there is a crash report. */
    private val privateFiles: Flow<Pair<Long, Boolean>> = looks.map {
        staging.usedBytes() to withContext(Dispatchers.IO) { crashes.exists() }
    }

    val state: StateFlow<SettingsUiState> = combine(
        store.settings,
        folder,
        refused,
        outputs.observeTotals(),
        privateFiles
    ) { settings, folder, refused, totals, (unfinished, hasCrashReport) ->
        settings.toUi().copy(
            folder = folder,
            refused = refused,
            files = totals.files,
            fileBytes = totals.bytes,
            unfinishedBytes = unfinished,
            hasCrashReport = hasCrashReport
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STAY_MILLIS), AppSettings().toUi())

    private fun AppSettings.toUi() = SettingsUiState(
        keepLocation = keepLocation,
        downloads = DownloadSettings(wifiOnly, parallelDownloads, linkHistory, updateDownloader)
    )

    fun look() {
        refused.value = null
        looks.update { it + 1 }
    }

    /** Files that are saved from now on go to [picked], and to the shared folders when it is null. */
    fun saveTo(picked: Uri?) {
        viewModelScope.launch {
            val before = store.settings.first().saveFolder?.toUri()
            val problem = picked?.let { tryOut(it) }
            refused.value = problem
            if (problem == null) store.update { it.copy(saveFolder = picked?.toString()) }
            val unused = if (problem == null) before else picked
            if (unused != null && unused != store.settings.first().saveFolder?.toUri()) release(unused)
        }
    }

    private suspend fun tryOut(folder: Uri): FolderProblem? = try {
        publisher.keepAccess(folder)
        publisher.findProblem(folder)
    } catch (e: SecurityException) {
        Log.w("Ta7weelSettings", "The folder gives no lasting access: ${e.javaClass.name}")
        FolderProblem.AccessLost
    }

    /** The library still has to open the files that are in the folder already. */
    private suspend fun release(folder: Uri) {
        val files = outputs.findPlaces()
        val isUsed = withContext(Dispatchers.Default) { files.any { SavedFiles.folderOf(it.uri.toUri()) == folder } }
        if (!isUsed) publisher.releaseAccess(folder)
    }

    fun keepLocation(keep: Boolean) = change { it.copy(keepLocation = keep) }

    fun change(downloads: DownloadSettings) = change {
        it.copy(
            wifiOnly = downloads.wifiOnly,
            parallelDownloads = downloads.parallel,
            linkHistory = downloads.linkHistory,
            updateDownloader = downloads.updateDownloader
        )
    }

    private fun change(how: (AppSettings) -> AppSettings) {
        viewModelScope.launch { store.update(how) }
    }

    private companion object {
        const val STAY_MILLIS = 5_000L
    }
}
