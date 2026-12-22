package com.ta7weel.feature.activity

import androidx.compose.runtime.Immutable
import com.ta7weel.core.designsystem.component.Fact
import com.ta7weel.core.designsystem.component.JobRowStatus

@Immutable
sealed interface ActivityUiState {
    data object Loading : ActivityUiState

    data object Failed : ActivityUiState

    data class Ready(val live: List<JobUi>, val finished: List<JobUi>) : ActivityUiState {
        fun job(id: String): JobUi? = (live + finished).find { it.id == id }
    }
}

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

/** What the user can do with a job. */
enum class JobAction { Cancel, Pause, Resume, UseMobileData, Share, Retry, Help }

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
