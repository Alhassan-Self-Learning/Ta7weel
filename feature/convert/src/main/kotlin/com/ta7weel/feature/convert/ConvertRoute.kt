package com.ta7weel.feature.convert

import android.graphics.Bitmap
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ta7weel.core.designsystem.component.ErrorState
import com.ta7weel.core.designsystem.format.rememberValueFormatter
import com.ta7weel.core.files.InputFile
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.MediaKind
import com.ta7weel.engine.api.PagePick

/**
 * The choices for the user's own files. [onStarted] gets the title of the batch, and is called when the screen
 * may close. [note] is shown with the choices. The choices start with [preset], if the files allow it.
 */
@Composable
fun ConvertRoute(
    files: List<InputFile>,
    note: String?,
    onStarted: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    preset: String? = null
) {
    val model: ConvertViewModel = hiltViewModel()
    LaunchedEffect(files, preset) { model.look(files, preset) }
    val choices by model.choices.collectAsStateWithLifecycle()
    val starting by model.starting.collectAsStateWithLifecycle()
    val started by rememberUpdatedState(onStarted)
    LaunchedEffect(starting) {
        (starting as? Starting.Done)?.let {
            model.seen()
            started(it.title)
        }
    }
    val shown = rememberFiles(files, note)
    val resources = LocalResources.current
    ConvertSheet(
        files = shown,
        choices = choices,
        actions = ConvertActions(
            onChoose = model::choose,
            onSavePreset = model::savePreset,
            onDeletePreset = model::deletePreset,
            onConvert = {
                model.start(shown.title, files) { resources.getString(R.string.convert_joined_name, base(it)) }
            },
            onUnlock = model::unlock,
            onArrange = model::arrange,
            picture = model::picture,
            onClose = onClose
        ),
        modifier = modifier,
        busy = starting != Starting.NotYet,
        playback = files.singleOrNull()?.let { file -> { rememberPlayback(file.uri) } }
    )
}

/** Without its ending, which belongs to the old format. */
private fun base(name: String) = name.substringBeforeLast('.').ifEmpty { name }

internal class ConvertActions(
    val onChoose: (Selection) -> Unit = {},
    val onSavePreset: (String) -> Unit = {},
    val onDeletePreset: () -> Unit = {},
    val onConvert: () -> Unit = {},
    val onUnlock: (PasswordQuestion, String) -> Unit = { _, _ -> },
    val onArrange: ((PageList) -> PageList) -> Unit = {},
    val picture: suspend (PagePick, Int) -> Bitmap? = { _, _ -> null },
    val onClose: () -> Unit = {}
)

@Composable
internal fun ConvertSheet(
    files: FilesUi,
    choices: Choices,
    actions: ConvertActions,
    modifier: Modifier = Modifier,
    busy: Boolean = false,
    playback: (@Composable () -> Playback)? = null
) = when (choices) {
    Choices.Loading -> ConvertLoading(files, modifier)

    Choices.Mixed -> Problem(
        stringResource(R.string.convert_mixed_title),
        stringResource(R.string.convert_mixed_body),
        actions.onClose,
        modifier
    )

    is Choices.Unsupported -> Problem(
        stringResource(R.string.convert_unsupported_title, choices.formats.first().label),
        stringResource(
            when (choices.formats.first().kind) {
                MediaKind.Image -> R.string.convert_unsupported_picture
                MediaKind.Video, MediaKind.Audio -> R.string.convert_unsupported_media
                MediaKind.Document -> R.string.convert_unsupported_body
            }
        ),
        actions.onClose,
        modifier
    )

    is Choices.Ready -> when (val problem = choices.document?.problem) {
        null -> ConvertOptions(files, choices, actions, modifier, busy, playback)

        else -> Problem(
            stringResource(
                if (problem ==
                    ErrorCode.DamagedFile
                ) {
                    R.string.convert_damaged_title
                } else {
                    R.string.convert_unreadable_title
                }
            ),
            stringResource(
                if (problem ==
                    ErrorCode.DamagedFile
                ) {
                    R.string.convert_damaged_body
                } else {
                    R.string.convert_unreadable_body
                }
            ),
            actions.onClose,
            modifier
        )
    }
}

@Composable
private fun Problem(title: String, body: String, onClose: () -> Unit, modifier: Modifier) = ErrorState(
    title = title,
    body = body,
    modifier = modifier.verticalScroll(rememberScrollState()),
    actionLabel = stringResource(R.string.convert_close),
    onAction = onClose
)

@Composable
internal fun rememberFiles(files: List<InputFile>, note: String?): FilesUi {
    val format = rememberValueFormatter()
    val formats = files.mapNotNull { it.format }
    val kind = formats.map(FileFormat::kind).distinct().singleOrNull()
    val size = files.map { it.size }.takeIf { null !in it }?.sumOf { it ?: 0 }?.let(format::fileSize)
    // The name keeps its own direction inside the sentence.
    val name = files.singleOrNull()?.let { "\u2068${it.name}\u2069" }
    return FilesUi(
        title = pluralStringResource(titleOf(kind), files.size, format.count(files.size)),
        supporting = when {
            name != null && size != null -> stringResource(R.string.convert_name_and_size, name, size)
            else -> name ?: size.orEmpty()
        },
        source = formats.distinct().singleOrNull()?.label ?: stringResource(R.string.convert_mixed_source),
        note = note
    )
}

private fun titleOf(kind: MediaKind?): Int = when (kind) {
    MediaKind.Image -> R.plurals.convert_photos
    MediaKind.Video -> R.plurals.convert_videos
    MediaKind.Audio -> R.plurals.convert_audio
    MediaKind.Document -> R.plurals.convert_documents
    null -> R.plurals.convert_files
}
