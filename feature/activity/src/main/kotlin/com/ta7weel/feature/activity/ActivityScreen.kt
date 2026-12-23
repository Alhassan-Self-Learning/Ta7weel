package com.ta7weel.feature.activity

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ta7weel.core.designsystem.R as DesignR
import com.ta7weel.core.designsystem.component.EmptyState
import com.ta7weel.core.designsystem.component.ErrorState
import com.ta7weel.core.designsystem.component.JobRow
import com.ta7weel.core.designsystem.component.LoadingState
import com.ta7weel.core.designsystem.component.Notice
import com.ta7weel.core.designsystem.component.RowAction
import com.ta7weel.core.designsystem.component.ScreenLayout
import com.ta7weel.core.designsystem.component.SectionTitle
import com.ta7weel.core.designsystem.theme.Spacing

/** Everything that is running, waiting or finished. */
@Composable
fun ActivityScreen(
    state: ActivityUiState,
    notices: List<ActivityNotice>,
    noticeActions: NoticeActions,
    onJob: (String) -> Unit,
    onAction: (String, JobAction) -> Unit,
    onChooseFiles: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    selectedJob: String? = null,
    onShareBatch: (String) -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {}
) {
    ScreenLayout(stringResource(R.string.activity_title), modifier, actions = actions) {
        when {
            state is ActivityUiState.Loading -> LoadingState(Modifier.padding(Spacing.s))

            state is ActivityUiState.Failed -> ErrorState(
                title = stringResource(R.string.activity_error_title),
                body = stringResource(R.string.activity_error_body),
                actionLabel = stringResource(R.string.activity_retry),
                onAction = onRetry
            )

            state is ActivityUiState.Ready && state.live.isEmpty() && state.finished.isEmpty() -> EmptyState(
                title = stringResource(R.string.activity_empty_title),
                body = stringResource(R.string.activity_empty_body),
                actionLabel = stringResource(R.string.activity_choose),
                onAction = onChooseFiles
            )

            state is ActivityUiState.Ready -> LazyColumn(
                contentPadding = PaddingValues(start = Spacing.s, end = Spacing.s, bottom = Spacing.xl),
                verticalArrangement = Arrangement.spacedBy(Spacing.s)
            ) {
                items(notices, key = { it.name }) {
                    PhoneNotice(it, noticeActions, Modifier.padding(horizontal = Spacing.s))
                }
                state.ready?.let { files ->
                    item(key = files.batchId) {
                        Notice(
                            files.text,
                            DesignR.drawable.ic_check,
                            Modifier.padding(horizontal = Spacing.s),
                            listOf(
                                RowAction(stringResource(R.string.activity_share_all)) { onShareBatch(files.batchId) }
                            )
                        )
                    }
                }
                jobs(R.string.activity_live, state.live, selectedJob, onJob, onAction)
                jobs(R.string.activity_finished, state.finished, selectedJob, onJob, onAction)
            }
        }
    }
}

@Composable
private fun PhoneNotice(notice: ActivityNotice, actions: NoticeActions, modifier: Modifier) = when (notice) {
    ActivityNotice.Offline ->
        Notice(stringResource(R.string.activity_offline), DesignR.drawable.ic_offline, modifier)

    ActivityNotice.AskForNotifications -> Notice(
        stringResource(R.string.activity_ask_notifications),
        DesignR.drawable.ic_notifications,
        modifier,
        listOf(
            RowAction(stringResource(R.string.activity_allow), onClick = actions.onAllowNotifications),
            RowAction(stringResource(R.string.activity_not_now), onClick = actions.onRefuseNotifications)
        )
    )

    ActivityNotice.StoppedByPhone -> Notice(
        stringResource(R.string.activity_stopped),
        DesignR.drawable.ic_battery,
        modifier,
        listOf(
            RowAction(stringResource(R.string.activity_help), onClick = actions.onHelp),
            RowAction(stringResource(R.string.activity_not_now), onClick = actions.onHideHelp)
        )
    )
}

private fun LazyListScope.jobs(
    title: Int,
    jobs: List<JobUi>,
    selected: String?,
    onJob: (String) -> Unit,
    onAction: (String, JobAction) -> Unit
) {
    if (jobs.isEmpty()) return
    item(key = title) {
        SectionTitle(
            stringResource(title),
            Modifier.padding(start = Spacing.m, end = Spacing.m, top = Spacing.m).padding(bottom = 2.dp)
        )
    }
    items(jobs, key = { it.id }) { job ->
        JobRow(
            title = job.title,
            source = job.source,
            target = job.target,
            status = job.status,
            onClick = { onJob(job.id) },
            selected = job.id == selected,
            action = job.actions.firstOrNull()?.let { action ->
                RowAction(stringResource(action.label), action.icon) { onAction(job.id, action) }
            }
        )
    }
}

internal val JobAction.label: Int
    get() = when (this) {
        JobAction.Cancel -> R.string.activity_cancel
        JobAction.Pause -> R.string.activity_pause
        JobAction.Resume -> R.string.activity_resume
        JobAction.UseMobileData -> R.string.activity_use_mobile_data
        JobAction.Share -> R.string.activity_share
        JobAction.Open -> R.string.activity_open
        JobAction.ConvertAgain -> R.string.activity_convert_again
        JobAction.Retry -> R.string.activity_retry
        JobAction.Help -> R.string.activity_help
    }

/** Short, familiar actions are icons. The others need their words. */
internal val JobAction.icon: Int?
    get() = when (this) {
        JobAction.Cancel -> DesignR.drawable.ic_close
        JobAction.Pause -> DesignR.drawable.ic_pause
        JobAction.Resume -> DesignR.drawable.ic_resume
        JobAction.Share -> DesignR.drawable.ic_share
        JobAction.Open -> DesignR.drawable.ic_open
        JobAction.ConvertAgain -> DesignR.drawable.ic_convert
        JobAction.UseMobileData, JobAction.Retry, JobAction.Help -> null
    }
