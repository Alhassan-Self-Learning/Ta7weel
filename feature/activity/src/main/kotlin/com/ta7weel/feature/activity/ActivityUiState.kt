package com.ta7weel.feature.activity

import androidx.compose.runtime.Immutable
import com.ta7weel.core.designsystem.component.Fact
import com.ta7weel.core.designsystem.component.JobRowStatus

@Immutable
sealed interface ActivityUiState {
    data object Loading : ActivityUiState

    data object Failed : ActivityUiState

    data class Ready(
        val live: List<JobUi>,
        val finished: List<JobUi>,
        /** The files that were converted together last. Null when it was a single one. */
        val ready: ReadyFiles? = null,
        val view: HistoryView = HistoryView(),
        /** What the menu offers. It is about the whole history, whatever the view shows of it. */
        val canRetryAll: Boolean = false,
        val canClear: Boolean = false,
        /** The finished jobs that are ticked. Null while none are being chosen. */
        val ticked: Set<String>? = null
    ) : ActivityUiState {
        /** Only what is on the screen. A ticked job that the filter hides must not be deleted unseen. */
        val tickedJobs: Set<String> get() = finished.map { it.id }.filter { it in ticked.orEmpty() }.toSet()

        fun job(id: String): JobUi? = (live + finished).find { it.id == id }
    }
}

/** Which part of the history is on the screen. [search] is null while the field is closed. */
@Immutable
data class HistoryView(val filter: HistoryFilter = HistoryFilter.All, val search: String? = null) {
    val isNarrowed: Boolean get() = filter != HistoryFilter.All || !search.isNullOrBlank()
}

/** A download that is converted afterwards counts as both. */
enum class HistoryFilter { All, Conversions, Downloads, Failed }

/** How long ago a job has to have ended to be cleared. */
enum class ClearAge(val days: Int) { Everything(0), SevenDays(7), ThirtyDays(30) }

/** What the menu of the list does. */
class HistoryActions(
    val onView: (HistoryView) -> Unit = {},
    val onRetryAll: () -> Unit = {},
    val onClear: () -> Unit = {},
    /** Null ends the choosing. */
    val onTick: (Set<String>?) -> Unit = {},
    val onDelete: (Set<String>) -> Unit = {}
)

@Immutable
data class JobUi(
    val id: String,
    val title: String,
    val source: String,
    val target: String,
    val status: JobRowStatus,
    val facts: List<Fact>,
    /** The first one is in the row as well. */
    val actions: List<JobAction>,
    /** Something about the result that the user has to know, such as another folder than the chosen one. */
    val note: String? = null
)

/** Results of one batch, to share all of them in one step. */
@Immutable
data class ReadyFiles(val batchId: String, val text: String)

/** What the user can do with a job. */
enum class JobAction { Cancel, Pause, Resume, TryNow, UseMobileData, Share, Open, ConvertAgain, Retry, Help, Delete }

/** Something about the phone that the list explains at its top. */
enum class ActivityNotice {
    Offline,

    /** Notifications have not been allowed or refused yet, and there is something to report. */
    AskForNotifications,

    /** The phone stopped a running job. */
    StoppedByPhone
}

/** What the notices offer. */
class NoticeActions(
    val onAllowNotifications: () -> Unit = {},
    val onRefuseNotifications: () -> Unit = {},
    val onHelp: () -> Unit = {},
    val onHideHelp: () -> Unit = {}
)
