package com.ta7weel.feature.activity

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.edit
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ta7weel.core.jobs.JobSnapshot
import com.ta7weel.core.jobs.JobSystem
import com.ta7weel.core.jobs.NetworkState
import com.ta7weel.core.model.JobKind
import com.ta7weel.core.model.JobState
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlin.time.Duration.Companion.days
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the job system knows, before it is put into words. */
internal sealed interface JobList {
    data object Loading : JobList

    data object Failed : JobList

    data class Loaded(val jobs: List<JobSnapshot>) : JobList
}

@HiltViewModel
internal class ActivityViewModel @Inject constructor(
    private val jobs: JobSystem,
    private val saved: SavedStateHandle,
    @param:ApplicationContext private val context: Context
) : ViewModel() {
    // In a file that is never backed up, because the answer belongs to this phone.
    private val preferences = context.getSharedPreferences("notices", Context.MODE_PRIVATE)
    private val attempts = MutableStateFlow(0)
    private val askForNotifications = MutableStateFlow(mayAsk())

    @OptIn(ExperimentalCoroutinesApi::class)
    val list: StateFlow<JobList> = attempts
        .flatMapLatest {
            jobs.jobs.map<List<JobSnapshot>, JobList> { JobList.Loaded(it) }.catch { emit(JobList.Failed) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STAY_MILLIS), JobList.Loading)

    val notices: StateFlow<List<ActivityNotice>> = combine(
        list,
        jobs.conditions,
        jobs.needsBackgroundHelp,
        askForNotifications
    ) { list, conditions, stopped, ask ->
        val live = (list as? JobList.Loaded)?.jobs.orEmpty().map { it.current.job }.filter { it.state in liveStates }
        buildList {
            if (ask && live.isNotEmpty()) add(ActivityNotice.AskForNotifications)
            if (stopped) add(ActivityNotice.StoppedByPhone)
            if (conditions.network == NetworkState.None && live.any { it.kind == JobKind.Download }) {
                add(ActivityNotice.Offline)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STAY_MILLIS), emptyList())

    /** True when the phone stopped a job before. The strongest setting is only worth suggesting then. */
    val hasBeenStopped: Boolean get() = jobs.hasBeenStopped

    private val shown = MutableStateFlow(
        HistoryView(
            filter = saved.get<String>(FILTER)?.let(HistoryFilter::valueOf) ?: HistoryFilter.All,
            search = saved[SEARCH]
        )
    )
    val view: StateFlow<HistoryView> = shown.asStateFlow()

    fun show(new: HistoryView) {
        shown.value = new
        saved[FILTER] = new.filter.name
        saved[SEARCH] = new.search
    }

    fun retryAll() {
        viewModelScope.launch { jobs.retryAllFailed() }
    }

    /** Only the list of jobs gets shorter. What they made stays, on the phone and in the library. */
    fun clear(age: ClearAge) {
        viewModelScope.launch { jobs.clearHistory(age.days.days) }
    }

    private val chosen = MutableStateFlow<Set<String>?>(null)

    /** The finished jobs the user has ticked. Null while none are being chosen. */
    val ticked: StateFlow<Set<String>?> = chosen.asStateFlow()

    fun tick(ids: Set<String>?) {
        chosen.value = ids
    }

    private val asked = MutableStateFlow(emptySet<String>())

    /** The jobs that the user has to confirm to delete. Empty while nothing is asked. */
    val deleting: StateFlow<Set<String>> = asked.asStateFlow()

    fun askToDelete(ids: Set<String>) {
        asked.value = ids
    }

    fun keep() {
        asked.value = emptySet()
    }

    /** Like [clear], this never touches a file. */
    fun delete() {
        val ids = asked.value
        keep()
        tick(null)
        viewModelScope.launch { jobs.deleteFromHistory(ids) }
    }

    fun reload() = attempts.update { it + 1 }

    /** Called after the user said yes, no or not now. The question does not come back. */
    fun notificationsAnswered() {
        preferences.edit { putBoolean(ASKED, true) }
        askForNotifications.value = false
    }

    fun helpSeen() = jobs.backgroundHelpSeen()

    /** What opens another screen or app belongs to the screen, and never gets here. */
    fun act(id: String, action: JobAction) {
        viewModelScope.launch {
            when (action) {
                JobAction.Cancel -> jobs.cancel(id)
                JobAction.Pause -> jobs.pause(id)
                JobAction.Resume, JobAction.TryNow -> jobs.resume(id)
                JobAction.Retry -> jobs.retry(id)
                JobAction.UseMobileData -> jobs.useAnyNetwork(id)
                JobAction.Delete -> askToDelete(setOf(id))
                JobAction.Share, JobAction.Open, JobAction.ConvertAgain, JobAction.Help -> Unit
            }
        }
    }

    private fun mayAsk(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        !preferences.getBoolean(ASKED, false) &&
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

    private companion object {
        const val ASKED = "asked_for_notifications"
        const val FILTER = "filter"
        const val SEARCH = "search"
        const val STAY_MILLIS = 5_000L
        val liveStates = setOf(JobState.Queued, JobState.Waiting, JobState.Running, JobState.Verifying)
    }
}
