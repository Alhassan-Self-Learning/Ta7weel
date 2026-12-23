package com.ta7weel.feature.library

import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.util.Log
import androidx.core.net.toUri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ta7weel.core.database.HistoryDatabase
import com.ta7weel.core.database.OutputEntity
import com.ta7weel.core.files.ChangeResult
import com.ta7weel.core.files.ConsentRequest
import com.ta7weel.core.files.Publisher
import com.ta7weel.core.files.SafeName
import com.ta7weel.core.files.SavedFiles
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.FolderProblem
import com.ta7weel.core.model.SearchText
import com.ta7weel.engine.api.ConversionPlanner
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.ZonedDateTime
import java.time.temporal.WeekFields
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What happened, in a line at the bottom of the screen. */
internal sealed interface LibraryMessage {
    data class Deleted(val count: Int) : LibraryMessage

    data class Moved(val count: Int) : LibraryMessage

    /** The copy is in the new folder, and Android did not let the old file go. */
    data class OriginalsStay(val count: Int) : LibraryMessage

    data class BadFolder(val problem: FolderProblem) : LibraryMessage

    data object NotMoved : LibraryMessage

    data object NotRenamed : LibraryMessage

    data object Gone : LibraryMessage

    data object NothingOpensIt : LibraryMessage

    data class TooMany(val most: Int) : LibraryMessage
}

/** A question to the user that is open now. */
internal sealed interface LibraryRequest {
    data class Delete(val files: List<OutputEntity>) : LibraryRequest

    data class Rename(val file: OutputEntity) : LibraryRequest

    data class PickFolder(val files: List<OutputEntity>) : LibraryRequest

    /** Android asks this one itself. */
    class Consent(val sender: IntentSender, val onYes: suspend () -> Unit, val onNo: suspend () -> Unit) :
        LibraryRequest

    /** These could not be deleted. Their entries still can. */
    data class RemoveAnyway(val files: List<OutputEntity>) : LibraryRequest
}

internal data class MoveProgress(val done: Int, val total: Int)

/** The files in the library, and everything that can be done with them. The list and the details share one. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
internal class LibraryViewModel @Inject constructor(
    database: HistoryDatabase,
    private val publisher: Publisher,
    private val planner: ConversionPlanner,
    private val saved: SavedStateHandle,
    @ApplicationContext context: Context
) : ViewModel() {
    private val outputs = database.outputs()
    private val attempts = MutableStateFlow(0)
    private val view = MutableStateFlow(
        LibraryView(
            filter = saved.get<String>(FILTER)?.let(LibraryFilter::valueOf) ?: LibraryFilter.All,
            sort = saved.get<String>(SORT)?.let(LibrarySort::valueOf) ?: LibrarySort.Newest,
            search = saved[SEARCH]
        )
    )
    private val ticked = MutableStateFlow<Set<String>?>(null)

    val thumbnails = Thumbnails(context.contentResolver)

    /** What an engine on this phone reads. */
    val readable: StateFlow<Set<FileFormat>> = flow { emit(planner.capabilities().flatMap { it.sources }.toSet()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STAY_MILLIS), emptySet())

    private val found: Flow<List<OutputEntity>> = view
        .map { SearchText.normalize(it.search.orEmpty()) }
        .distinctUntilChanged()
        .flatMapLatest { if (it.isEmpty()) all() else outputs.observeMatching(it) }

    /** Thousands of files take a moment to read. The newest are on the screen at once, and the others follow. */
    private fun all(): Flow<List<OutputEntity>> = flow {
        val fromTheTop = view.value.filter == LibraryFilter.All && view.value.sort == LibrarySort.Newest
        // Only the first time. Later it would cut off a list that the user has scrolled down.
        if (state.value == LibraryUiState.Loading && fromTheTop) {
            outputs.findNewest(FIRST_FILES).takeIf { it.size == FIRST_FILES }?.let { emit(it) }
        }
        emitAll(outputs.observeAll())
    }

    /** Thousands of files are sorted here and not on the main thread. */
    private val items: Flow<Pair<LibraryView, List<LibraryItem>>> = combine(found, view) { files, view ->
        val weekStart = WeekFields.of(Locale.getDefault()).firstDayOfWeek
        view to libraryItems(files, view, ZonedDateTime.now(), weekStart)
    }.flowOn(Dispatchers.Default)

    val state: StateFlow<LibraryUiState> = attempts
        .flatMapLatest {
            combine(items, ticked, readable) { (view, items), ticked, readable ->
                LibraryUiState.Ready(view, items, ticked, readable) as LibraryUiState
            }.catch { emit(LibraryUiState.Failed) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STAY_MILLIS), LibraryUiState.Loading)

    private val currentRequest = MutableStateFlow<LibraryRequest?>(null)
    val request: StateFlow<LibraryRequest?> = currentRequest.asStateFlow()
    private val moving = MutableStateFlow<MoveProgress?>(null)
    val moveProgress: StateFlow<MoveProgress?> = moving.asStateFlow()
    private val said = Channel<LibraryMessage>(Channel.BUFFERED)
    val messages: Flow<LibraryMessage> = said.receiveAsFlow()
    private var checking: Job? = null
    private var opened: LibraryRequest? = null

    fun file(id: String): Flow<OutputEntity?> = outputs.observe(id)

    fun reload() = attempts.update { it + 1 }

    fun show(new: LibraryView) {
        view.value = new
        saved[FILTER] = new.filter.name
        saved[SORT] = new.sort.name
        saved[SEARCH] = new.search
    }

    /** Null ends the choosing. */
    fun tick(ids: Set<String>?) {
        ticked.value = ids
    }

    fun say(message: LibraryMessage) {
        said.trySend(message)
    }

    /** Finds files that were deleted, moved or put back outside Ta7weel. Call each time the library comes to view. */
    fun check() {
        // One that is still running can have passed a file that was deleted since.
        checking?.cancel()
        checking = viewModelScope.launch(Dispatchers.Default) {
            val files = outputs.findPlaces()
            val missing = publisher.saved.findMissing(files.map { it.uri.toUri() })
            val changes = files.mapNotNull { file ->
                missing[file.uri.toUri()]?.takeIf { it != file.missing }?.let { file.id to it }
            }
            if (changes.isNotEmpty()) outputs.setMissing(changes.toMap())
        }
    }

    fun ask(request: LibraryRequest) {
        currentRequest.value = request
    }

    /** True only once for each request, so that turning the phone does not open Android's screen again. */
    fun opens(request: LibraryRequest): Boolean = (opened !== request).also { opened = request }

    fun dismiss() {
        currentRequest.value = null
    }

    fun answer(consent: LibraryRequest.Consent, yes: Boolean) {
        dismiss()
        viewModelScope.launch { if (yes) consent.onYes() else consent.onNo() }
    }

    fun removeFromList(files: List<OutputEntity>) {
        dismiss()
        tick(null)
        viewModelScope.launch { outputs.deleteAll(files.map { it.id }) }
    }

    fun delete(files: List<OutputEntity>) {
        dismiss()
        tick(null)
        viewModelScope.launch { delete(files, deleted = 0, refused = emptyList()) }
    }

    private suspend fun delete(files: List<OutputEntity>, deleted: Int, refused: List<OutputEntity>) {
        val byAddress = files.groupBy { it.uri.toUri() }
        fun entriesOf(addresses: List<Uri>) = addresses.flatMap { byAddress[it].orEmpty() }
        val result = publisher.saved.delete(byAddress.keys.toList())
        val gone = entriesOf(result.deleted)
        outputs.deleteAll(gone.map { it.id })
        val count = deleted + gone.size
        val allRefused = refused + entriesOf(result.refused)
        val consent = result.consent ?: return finishDeleting(count, allRefused)
        val asked = entriesOf(consent.files)
        val later = entriesOf(result.afterwards)
        currentRequest.value = LibraryRequest.Consent(
            sender = consent.sender,
            onYes = {
                if (consent.completes) {
                    outputs.deleteAll(asked.map { it.id })
                    delete(later, count + asked.size, allRefused)
                } else {
                    delete(asked + later, count, allRefused)
                }
            },
            // One no is meant for the rest as well. Nobody wants to be asked fifty times.
            onNo = { finishDeleting(count, allRefused) }
        )
    }

    private fun finishDeleting(count: Int, refused: List<OutputEntity>) {
        if (count > 0) say(LibraryMessage.Deleted(count))
        if (refused.isNotEmpty()) currentRequest.value = LibraryRequest.RemoveAnyway(refused)
    }

    fun rename(file: OutputEntity, typed: String) {
        dismiss()
        val name = SafeName.renamed(typed, file.name) ?: return
        if (name == file.name) return
        tick(null)
        viewModelScope.launch { renameTo(file, name) }
    }

    private suspend fun renameTo(file: OutputEntity, name: String) {
        when (val result = publisher.saved.rename(file.uri.toUri(), name)) {
            is ChangeResult.Done -> outputs.setPlace(file.id, result.uri.toString(), result.name, file.folder)
            is ChangeResult.Ask -> askAndroid(result.consent) { renameTo(file, name) }
            ChangeResult.Gone -> markGone(file)
            ChangeResult.Refused, is ChangeResult.BadFolder -> say(LibraryMessage.NotRenamed)
        }
    }

    private fun askAndroid(consent: ConsentRequest, onYes: suspend () -> Unit) {
        currentRequest.value = LibraryRequest.Consent(consent.sender, onYes, onNo = {})
    }

    private suspend fun markGone(file: OutputEntity) {
        outputs.setMissing(file.id, true)
        say(LibraryMessage.Gone)
    }

    /** Copies the files one after the other. Closing the app in between leaves the rest where they were. */
    fun move(files: List<OutputEntity>, folder: Uri) {
        dismiss()
        tick(null)
        viewModelScope.launch {
            try {
                publisher.keepAccess(folder)
            } catch (e: SecurityException) {
                Log.w(TAG, "The folder gives no lasting access: ${e.javaClass.name}")
                say(LibraryMessage.BadFolder(FolderProblem.AccessLost))
                return@launch
            }
            try {
                moveAll(files.filter { SavedFiles.folderOf(it.uri.toUri()) != folder }, folder)
            } finally {
                moving.value = null
            }
        }
    }

    private suspend fun moveAll(files: List<OutputEntity>, folder: Uri) {
        var moved = 0
        var originals = 0
        var failed = 0
        for ((index, file) in files.withIndex()) {
            moving.value = MoveProgress(index + 1, files.size)
            val result = publisher.saved.move(file.uri.toUri(), file.name, file.mimeType, folder) { copy ->
                outputs.setPlace(file.id, copy.uri.toString(), copy.name, copy.folder)
            }
            when (result) {
                is ChangeResult.Done -> if (result.originalStays) originals++ else moved++
                is ChangeResult.BadFolder -> return say(LibraryMessage.BadFolder(result.problem))
                ChangeResult.Gone -> outputs.setMissing(file.id, true)
                ChangeResult.Refused, is ChangeResult.Ask -> failed++
            }
        }
        say(
            when {
                failed > 0 -> LibraryMessage.NotMoved
                originals > 0 -> LibraryMessage.OriginalsStay(originals)
                moved > 0 -> LibraryMessage.Moved(moved)
                files.isEmpty() -> LibraryMessage.Moved(0)
                else -> LibraryMessage.Gone
            }
        )
    }

    private companion object {
        const val FILTER = "filter"
        const val SORT = "sort"
        const val SEARCH = "search"
        const val FIRST_FILES = 60
        const val STAY_MILLIS = 5_000L
        const val TAG = "Ta7weelLibrary"
    }
}
