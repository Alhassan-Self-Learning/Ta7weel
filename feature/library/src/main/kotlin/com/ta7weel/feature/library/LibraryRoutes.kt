package com.ta7weel.feature.library

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ta7weel.core.database.OutputEntity
import com.ta7weel.core.files.FileIntents
import kotlinx.coroutines.flow.map

/** Every file Ta7weel has saved. */
@Composable
fun LibraryRoute(
    onFile: (String) -> Unit,
    onChooseFiles: () -> Unit,
    onConvertAgain: (List<Uri>) -> Unit,
    modifier: Modifier = Modifier,
    selectedFile: String? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    val model: LibraryViewModel = hiltViewModel()
    val state by model.state.collectAsStateWithLifecycle()
    val moving by model.moveProgress.collectAsStateWithLifecycle()
    LifecycleStartEffect(model) {
        model.check()
        onStopOrDispose {}
    }
    LibraryScreen(
        state = state,
        onView = model::show,
        onTick = model::tick,
        onFile = onFile,
        onAction = rememberFileActions(model, onConvertAgain),
        onChooseFiles = onChooseFiles,
        onRetry = model::reload,
        modifier = modifier,
        moving = moving?.let { it.done to it.total },
        selectedFile = selectedFile,
        thumbnail = { rememberThumbnail(model.thumbnails, it) },
        actions = actions
    )
}

/** One file. [onGone] is called when it is not in the library any more. */
@Composable
fun FileDetailRoute(id: String, onBack: (() -> Unit)?, onGone: () -> Unit, onConvertAgain: (List<Uri>) -> Unit) {
    val model: LibraryViewModel = hiltViewModel()
    val readable by model.readable.collectAsStateWithLifecycle()
    // A pair, because "not read yet" is something else than "gone".
    val found by remember(id) { model.file(id).map { it to true } }.collectAsStateWithLifecycle(null to false)
    val (file, isRead) = found
    val gone by rememberUpdatedState(onGone)
    LaunchedEffect(isRead && file == null) { if (isRead && file == null) gone() }
    val onAction = rememberFileActions(model, onConvertAgain)
    if (file != null) {
        FileDetailScreen(
            file = file,
            actions = actionsFor(listOf(file), readable),
            onBack = onBack,
            onAction = { onAction(it, listOf(file)) },
            picture = rememberThumbnail(model.thumbnails, file)
        )
    }
}

/**
 * The questions and answers around the files. Put it once above the screens, because the list and the details can
 * be visible together. [onMessage] shows a line at the bottom.
 */
@Composable
fun LibraryQuestions(onMessage: (String) -> Unit) {
    val model: LibraryViewModel = hiltViewModel()
    val request by model.request.collectAsStateWithLifecycle()
    val texts by rememberUpdatedState(rememberLibraryTexts())
    val say by rememberUpdatedState(onMessage)
    LaunchedEffect(model) { model.messages.collect { say(texts.message(it)) } }

    val folderPicker = rememberLauncherForActivityResult(OpenDocumentTree()) { folder ->
        val asked = model.request.value as? LibraryRequest.PickFolder
        if (folder != null && asked != null) model.move(asked.files, folder) else model.dismiss()
    }
    val consentScreen = rememberLauncherForActivityResult(StartIntentSenderForResult()) { result ->
        (model.request.value as? LibraryRequest.Consent)?.let {
            model.answer(it, result.resultCode == Activity.RESULT_OK)
        }
    }
    LaunchedEffect(request) {
        when (val now = request) {
            is LibraryRequest.PickFolder -> try {
                if (model.opens(now)) folderPicker.launch(null)
            } catch (_: ActivityNotFoundException) {
                model.dismiss()
                model.say(LibraryMessage.NotMoved)
            }

            is LibraryRequest.Consent ->
                if (model.opens(now)) consentScreen.launch(IntentSenderRequest.Builder(now.sender).build())

            else -> Unit
        }
    }
    when (val now = request) {
        is LibraryRequest.Delete -> DeleteDialog(now.files.size, { model.delete(now.files) }, model::dismiss)

        is LibraryRequest.Rename -> RenameDialog(now.file.name, { model.rename(now.file, it) }, model::dismiss)

        is LibraryRequest.RemoveAnyway ->
            RemoveAnywayDialog(now.files.size, { model.removeFromList(now.files) }, model::dismiss)

        is LibraryRequest.PickFolder, is LibraryRequest.Consent, null -> Unit
    }
}

@Composable
private fun rememberFileActions(
    model: LibraryViewModel,
    onConvertAgain: (List<Uri>) -> Unit
): (FileAction, List<OutputEntity>) -> Unit {
    val context = LocalContext.current
    val convertAgain by rememberUpdatedState(onConvertAgain)
    return remember(model, context) {
        { action, files ->
            when (action) {
                FileAction.Open -> files.firstOrNull()?.let {
                    if (!context.tryToStart(FileIntents.view(it.uri.toUri(), it.mimeType))) {
                        model.say(LibraryMessage.NothingOpensIt)
                    }
                }

                FileAction.Share -> if (files.size > FileIntents.MOST_SHARED) {
                    model.say(LibraryMessage.TooMany(FileIntents.MOST_SHARED))
                } else if (files.isNotEmpty()) {
                    val share = FileIntents.share(files.map { it.uri.toUri() to it.mimeType })
                    context.tryToStart(Intent.createChooser(share, null))
                    model.tick(null)
                }

                FileAction.ConvertAgain -> {
                    model.tick(null)
                    convertAgain(files.map { it.uri.toUri() })
                }

                FileAction.Rename -> files.firstOrNull()?.let { model.ask(LibraryRequest.Rename(it)) }

                FileAction.Move -> model.ask(LibraryRequest.PickFolder(files))

                FileAction.Delete -> model.ask(LibraryRequest.Delete(files))

                FileAction.RemoveFromList -> model.removeFromList(files)
            }
        }
    }
}

private fun Context.tryToStart(intent: Intent): Boolean = try {
    startActivity(intent)
    true
} catch (_: ActivityNotFoundException) {
    false
}

@Composable
private fun rememberThumbnail(thumbnails: Thumbnails, file: OutputEntity): ImageBitmap? =
    produceState(thumbnails.find(file), file.uri, file.missing) { value = thumbnails.load(file) }.value
