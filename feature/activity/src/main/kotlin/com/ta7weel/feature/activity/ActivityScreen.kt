package com.ta7weel.feature.activity

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ta7weel.core.designsystem.R as DesignR
import com.ta7weel.core.designsystem.component.DialogButton
import com.ta7weel.core.designsystem.component.EmptyState
import com.ta7weel.core.designsystem.component.ErrorState
import com.ta7weel.core.designsystem.component.JobRow
import com.ta7weel.core.designsystem.component.LoadingState
import com.ta7weel.core.designsystem.component.MoreMenu
import com.ta7weel.core.designsystem.component.Notice
import com.ta7weel.core.designsystem.component.OptionChip
import com.ta7weel.core.designsystem.component.RoundButton
import com.ta7weel.core.designsystem.component.RowAction
import com.ta7weel.core.designsystem.component.ScreenLayout
import com.ta7weel.core.designsystem.component.SearchField
import com.ta7weel.core.designsystem.component.SectionTitle
import com.ta7weel.core.designsystem.format.rememberValueFormatter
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
    history: HistoryActions = HistoryActions(),
    actions: @Composable RowScope.() -> Unit = {}
) {
    val ready = state as? ActivityUiState.Ready
    val chooseLabel = stringResource(R.string.activity_choose_several)
    // Nothing to look through yet.
    val isNew = ready != null && ready.live.isEmpty() && ready.finished.isEmpty() &&
        !ready.view.isNarrowed && ready.view.search == null
    val isTicking = ready?.ticked != null && !isNew
    val tickedJobs = remember(ready) { ready?.tickedJobs.orEmpty() }
    BackHandler(enabled = isTicking) { history.onTick(null) }
    BackHandler(enabled = !isTicking && ready?.view?.search != null) {
        ready?.view?.let { history.onView(it.copy(search = null)) }
    }
    ScreenLayout(
        title = if (isTicking) {
            counted(R.plurals.activity_ticked, tickedJobs.size)
        } else {
            stringResource(R.string.activity_title)
        },
        modifier = modifier,
        onBack = if (isTicking) ({ history.onTick(null) }) else null,
        actions = {
            if (ready != null && isTicking) {
                TickedActions(ready, tickedJobs, history)
            } else {
                if (ready != null && !isNew) ListActions(ready, history)
                actions()
            }
        }
    ) {
        if (ready != null && !isNew) Narrowing(ready.view, history.onView)
        when {
            state is ActivityUiState.Loading -> LoadingState(Modifier.padding(Spacing.s))

            state is ActivityUiState.Failed -> ErrorState(
                title = stringResource(R.string.activity_error_title),
                body = stringResource(R.string.activity_error_body),
                actionLabel = stringResource(R.string.activity_retry),
                onAction = onRetry
            )

            isNew -> EmptyState(
                title = stringResource(R.string.activity_empty_title),
                body = stringResource(R.string.activity_empty_body),
                actionLabel = stringResource(R.string.activity_choose),
                onAction = onChooseFiles
            )

            state is ActivityUiState.Ready && state.live.isEmpty() && state.finished.isEmpty() -> EmptyState(
                stringResource(R.string.activity_none_title),
                stringResource(
                    if (state.view.search.isNullOrBlank()) R.string.activity_none_body else R.string.activity_not_found
                )
            )

            state is ActivityUiState.Ready -> LazyColumn(
                contentPadding = PaddingValues(
                    start = Spacing.s,
                    end = Spacing.s,
                    top = Spacing.s,
                    bottom = Spacing.xl
                ),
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
                jobs(
                    R.string.activity_finished,
                    state.finished,
                    selectedJob,
                    onJob,
                    onAction,
                    Ticking(state.ticked, chooseLabel, history.onTick)
                )
            }
        }
    }
}

@Composable
private fun ListActions(state: ActivityUiState.Ready, history: HistoryActions) {
    if (state.view.search == null) {
        RoundButton(
            DesignR.drawable.ic_search,
            stringResource(R.string.activity_search),
            { history.onView(state.view.copy(search = "")) }
        )
    }
    MoreMenu(stringResource(R.string.activity_more)) {
        Item(
            stringResource(R.string.activity_choose_several),
            { history.onTick(emptySet()) },
            enabled = state.finished.isNotEmpty()
        )
        Item(stringResource(R.string.activity_retry_all), history.onRetryAll, enabled = state.canRetryAll)
        Item(stringResource(R.string.activity_clear), history.onClear, enabled = state.canClear)
    }
}

@Composable
private fun TickedActions(state: ActivityUiState.Ready, tickedJobs: Set<String>, history: HistoryActions) {
    if (tickedJobs.isNotEmpty()) {
        RoundButton(
            DesignR.drawable.ic_delete,
            stringResource(R.string.activity_delete),
            { history.onDelete(tickedJobs) }
        )
    }
    MoreMenu(stringResource(R.string.activity_more)) {
        Item(stringResource(R.string.activity_tick_all), { history.onTick(state.finished.map { it.id }.toSet()) })
    }
}

@Composable
private fun counted(plural: Int, count: Int): String =
    pluralStringResource(plural, count, rememberValueFormatter().count(count))

@Composable
private fun Narrowing(view: HistoryView, onView: (HistoryView) -> Unit) {
    view.search?.let { text ->
        SearchField(
            text = text,
            label = stringResource(R.string.activity_search_label),
            closeLabel = stringResource(R.string.activity_search_close),
            onChange = { onView(view.copy(search = it)) },
            modifier = Modifier.padding(horizontal = Spacing.screen).padding(bottom = Spacing.s)
        )
    }
    LazyRow(
        modifier = Modifier.selectableGroup(),
        contentPadding = PaddingValues(horizontal = Spacing.screen),
        horizontalArrangement = Arrangement.spacedBy(Spacing.s)
    ) {
        items(HistoryFilter.entries) {
            OptionChip(stringResource(it.label), it == view.filter, { onView(view.copy(filter = it)) })
        }
    }
}

private val HistoryFilter.label: Int
    get() = when (this) {
        HistoryFilter.All -> R.string.activity_filter_all
        HistoryFilter.Conversions -> R.string.activity_filter_conversions
        HistoryFilter.Downloads -> R.string.activity_filter_downloads
        HistoryFilter.Failed -> R.string.activity_filter_failed
    }

/** Nobody may think that this deletes files, so the question says that they stay. */
@Composable
internal fun ClearHistoryDialog(onClear: (ClearAge) -> Unit, onCancel: () -> Unit) {
    var chosen by rememberSaveable { mutableStateOf(ClearAge.Everything) }
    val format = rememberValueFormatter()
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.activity_clear_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
                Text(stringResource(R.string.activity_clear_body))
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    ClearAge.entries.forEach { age ->
                        val label = if (age == ClearAge.Everything) {
                            stringResource(R.string.activity_clear_everything)
                        } else {
                            pluralStringResource(R.plurals.activity_clear_older, age.days, format.count(age.days))
                        }
                        OptionChip(label, age == chosen, { chosen = age })
                    }
                }
            }
        },
        confirmButton = {
            DialogButton(stringResource(R.string.activity_clear), { onClear(chosen) })
        },
        dismissButton = { DialogButton(stringResource(R.string.activity_keep), onCancel) }
    )
}

/** As with [ClearHistoryDialog], the files stay, and the question says so. */
@Composable
internal fun DeleteJobsDialog(count: Int, onDelete: () -> Unit, onCancel: () -> Unit) = AlertDialog(
    onDismissRequest = onCancel,
    title = { Text(counted(R.plurals.activity_delete_title, count)) },
    text = { Text(stringResource(R.string.activity_delete_body)) },
    confirmButton = { DialogButton(stringResource(R.string.activity_delete), onDelete) },
    dismissButton = { DialogButton(stringResource(R.string.activity_cancel), onCancel) }
)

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

/** How finished jobs are chosen. A long press starts it, and [ticked] is null before that. */
private class Ticking(val ticked: Set<String>?, val label: String, val onTick: (Set<String>?) -> Unit) {
    fun toggle(id: String) = ticked.orEmpty().let { onTick(if (id in it) it - id else it + id) }
}

private fun LazyListScope.jobs(
    title: Int,
    jobs: List<JobUi>,
    selected: String?,
    onJob: (String) -> Unit,
    onAction: (String, JobAction) -> Unit,
    /** Null for jobs that have not ended. They keep working while others are chosen. */
    ticking: Ticking? = null
) {
    val ticked = ticking?.ticked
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
            onClick = { if (ticked == null) onJob(job.id) else ticking.toggle(job.id) },
            selected = job.id == selected,
            action = job.actions.firstOrNull()?.let { action ->
                RowAction(stringResource(action.label), action.icon) { onAction(job.id, action) }
            },
            ticked = ticked?.contains(job.id),
            onLongClick = ticking?.let { { it.toggle(job.id) } },
            onLongClickLabel = ticking?.label?.takeIf { ticked == null }
        )
    }
}

internal val JobAction.label: Int
    get() = when (this) {
        JobAction.Cancel -> R.string.activity_cancel
        JobAction.Pause -> R.string.activity_pause
        JobAction.Resume -> R.string.activity_resume
        JobAction.TryNow -> R.string.activity_try_now
        JobAction.UseMobileData -> R.string.activity_use_mobile_data
        JobAction.Share -> R.string.activity_share
        JobAction.Open -> R.string.activity_open
        JobAction.ConvertAgain -> R.string.activity_convert_again
        JobAction.Retry -> R.string.activity_retry
        JobAction.Help -> R.string.activity_help
        JobAction.Delete -> R.string.activity_delete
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
        JobAction.Delete -> DesignR.drawable.ic_delete
        JobAction.TryNow, JobAction.UseMobileData, JobAction.Retry, JobAction.Help -> null
    }
