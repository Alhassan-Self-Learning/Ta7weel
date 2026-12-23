package com.ta7weel.feature.activity

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ta7weel.core.database.OutputEntity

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
    ActivityScreen(
        state = rememberUiState(list),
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
        actions = actions
    )
}

/** One job in full. Shows nothing when the job is gone from the history. */
@Composable
fun JobDetailRoute(id: String, onBack: (() -> Unit)?, onConvertAgain: (List<Uri>) -> Unit, onHelp: () -> Unit) {
    val model: ActivityViewModel = hiltViewModel()
    val list by model.list.collectAsStateWithLifecycle()
    val onAction = rememberJobActions(model, list, onConvertAgain, onHelp)
    val job = (rememberUiState(list) as? ActivityUiState.Ready)?.job(id) ?: return
    JobDetailScreen(job, onBack, onAction = { onAction(id, it) })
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

@Composable
private fun rememberUiState(list: JobList): ActivityUiState {
    val texts = rememberJobTexts()
    return remember(list, texts) {
        when (list) {
            JobList.Loading -> ActivityUiState.Loading
            JobList.Failed -> ActivityUiState.Failed
            is JobList.Loaded -> texts.list(list.jobs)
        }
    }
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
        val results = (list as? JobList.Loaded)?.jobs?.find { it.job.id == id }?.outputs.orEmpty()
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
    val view = Intent(Intent.ACTION_VIEW)
        .setDataAndType(output.uri.toUri(), output.mimeType)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        startActivity(view)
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

/** Other apps may read exactly these files, and only because the permission is given here by name. */
internal fun shareIntent(outputs: List<OutputEntity>): Intent {
    val addresses = outputs.map { it.uri.toUri() }
    val types = outputs.map { it.mimeType }.distinct()
    val intent = if (addresses.size == 1) {
        Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, addresses.single())
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(addresses))
    }
    intent.type = types.singleOrNull() ?: "*/*"
    intent.clipData = ClipData(null, types.toTypedArray(), ClipData.Item(addresses.first())).apply {
        addresses.drop(1).forEach { addItem(ClipData.Item(it)) }
    }
    return intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
}
