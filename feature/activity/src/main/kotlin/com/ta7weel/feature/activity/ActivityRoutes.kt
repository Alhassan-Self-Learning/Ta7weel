package com.ta7weel.feature.activity

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ta7weel.core.database.OutputEntity
import com.ta7weel.core.files.FileIntents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The list of jobs, with the real ones in it. */
@Composable
fun ActivityRoute(
    onJob: (String) -> Unit,
    onChooseFiles: () -> Unit,
    onConvertAgain: (List<Uri>) -> Unit,
    onHelp: () -> Unit,
    modifier: Modifier = Modifier,
    selectedJob: String? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    val model: ActivityViewModel = hiltViewModel()
    val list by model.list.collectAsStateWithLifecycle()
    val notices by model.notices.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val onAction = rememberJobActions(model, list, onConvertAgain, onHelp)
    // Whatever the answer is, the jobs go on.
    val permission = rememberLauncherForActivityResult(RequestPermission()) { model.notificationsAnswered() }
    val view by model.view.collectAsStateWithLifecycle()
    val ticked by model.ticked.collectAsStateWithLifecycle()
    var isClearing by rememberSaveable { mutableStateOf(false) }
    if (isClearing) {
        ClearHistoryDialog(
            onClear = {
                isClearing = false
                model.clear(it)
            },
            onCancel = { isClearing = false }
        )
    }
    ActivityScreen(
        state = rememberUiState(list, view).let { if (it is ActivityUiState.Ready) it.copy(ticked = ticked) else it },
        notices = notices,
        noticeActions = NoticeActions(
            onAllowNotifications = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            },
            onRefuseNotifications = model::notificationsAnswered,
            onHelp = onHelp,
            onHideHelp = model::helpSeen
        ),
        onJob = onJob,
        onAction = onAction,
        onChooseFiles = onChooseFiles,
        onRetry = model::reload,
        modifier = modifier,
        selectedJob = selectedJob,
        onShareBatch = { batch -> (list as? JobList.Loaded)?.let { context.share(resultsOf(it.jobs, batch)) } },
        history = HistoryActions(
            onView = model::show,
            onRetryAll = model::retryAll,
            onClear = { isClearing = true },
            onTick = model::tick,
            onDelete = model::askToDelete
        ),
        actions = actions
    )
}

/** One job in full. [onGone] is called when it is not in the history any more. */
@Composable
fun JobDetailRoute(
    id: String,
    onBack: (() -> Unit)?,
    onGone: () -> Unit,
    onConvertAgain: (List<Uri>) -> Unit,
    onHelp: () -> Unit
) {
    val model: ActivityViewModel = hiltViewModel()
    val list by model.list.collectAsStateWithLifecycle()
    val onAction = rememberJobActions(model, list, onConvertAgain, onHelp)
    val texts = rememberJobTexts()
    // The job stays on the screen when the list beside it leaves it out.
    val job = remember(list, texts, id) { (list as? JobList.Loaded)?.jobs?.find { it.job.id == id }?.let(texts::job) }
    val isGone = list is JobList.Loaded && job == null
    val gone by rememberUpdatedState(onGone)
    LaunchedEffect(isGone) { if (isGone) gone() }
    if (job != null) JobDetailScreen(job, onBack, onAction = { onAction(id, it) })
}

/** The question before jobs are deleted. Put it once above the screens, because the list and a job can both ask it. */
@Composable
fun ActivityQuestions() {
    val model: ActivityViewModel = hiltViewModel()
    val deleting by model.deleting.collectAsStateWithLifecycle()
    if (deleting.isNotEmpty()) DeleteJobsDialog(deleting.size, model::delete, model::keep)
}

@Composable
fun BackgroundHelpRoute(onBack: () -> Unit) {
    val model: ActivityViewModel = hiltViewModel()
    val context = LocalContext.current
    LaunchedEffect(model) { model.helpSeen() }
    BackgroundHelpScreen(
        maker = PhoneMaker.current,
        offerStrongest = model.hasBeenStopped,
        onBack = onBack,
        onOpen = { context.openPhoneSetting(it) }
    )
}

/** The history can have thousands of jobs, and a running one changes it every second. */
@Composable
private fun rememberUiState(list: JobList, view: HistoryView): ActivityUiState {
    val texts = rememberJobTexts()
    var state by remember(texts) { mutableStateOf(texts.state(list, view)) }
    LaunchedEffect(list, view, texts) { state = withContext(Dispatchers.Default) { texts.state(list, view) } }
    return state
}

private fun JobTexts.state(list: JobList, view: HistoryView): ActivityUiState = when (list) {
    JobList.Loading -> ActivityUiState.Loading
    JobList.Failed -> ActivityUiState.Failed
    is JobList.Loaded -> list(list.jobs, view)
}

@Composable
private fun rememberJobActions(
    model: ActivityViewModel,
    list: JobList,
    onConvertAgain: (List<Uri>) -> Unit,
    onHelp: () -> Unit
): (String, JobAction) -> Unit {
    val context = LocalContext.current
    return { id, action ->
        val results = (list as? JobList.Loaded)?.jobs?.find { it.job.id == id }?.results.orEmpty()
        when (action) {
            JobAction.Share -> context.share(results)
            JobAction.Open -> results.firstOrNull()?.let(context::open)
            JobAction.ConvertAgain -> if (results.isNotEmpty()) onConvertAgain(results.map { it.uri.toUri() })
            JobAction.Help -> onHelp()
            else -> model.act(id, action)
        }
    }
}

/** The first tap on a phone asks which app should open this kind of file. */
private fun Context.open(output: OutputEntity) {
    try {
        startActivity(FileIntents.view(output.uri.toUri(), output.mimeType))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(this, R.string.activity_open_nothing, Toast.LENGTH_LONG).show()
    }
}

private fun Context.share(outputs: List<OutputEntity>) {
    if (outputs.isEmpty()) return
    val chooser = Intent.createChooser(shareIntent(outputs), null)
    try {
        startActivity(chooser)
    } catch (_: ActivityNotFoundException) {
        // A phone without any app that takes files. There is nothing better to offer.
    }
}

internal fun shareIntent(outputs: List<OutputEntity>): Intent =
    FileIntents.share(outputs.take(FileIntents.MOST_SHARED).map { it.uri.toUri() to it.mimeType })
