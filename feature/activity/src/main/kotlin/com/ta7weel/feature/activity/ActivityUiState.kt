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
    val action: JobAction?,
    val facts: List<Fact>
)

/** What the user can do with a job from its row. */
enum class JobAction { Cancel, UseMobileData, Share, Retry }
