package com.ta7weel.feature.convert

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ta7weel.core.designsystem.component.ErrorState
import com.ta7weel.core.designsystem.format.rememberValueFormatter
import com.ta7weel.core.files.InputFile
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.MediaKind

/**
 * The choices for the user's own files. [onStarted] gets the title of the batch, and is called when the screen
 * may close. [note] is shown with the choices.
 */
@Composable
fun ConvertRoute(
    files: List<InputFile>,
    note: String?,
    onStarted: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val model: ConvertViewModel = hiltViewModel()
    val starting by model.starting.collectAsStateWithLifecycle()
    val started by rememberUpdatedState(onStarted)
    LaunchedEffect(starting) {
        (starting as? Starting.Done)?.let {
            model.seen()
            started(it.title)
        }
    }
    val options = rememberConvertOptions(files, note)
    if (options.formats.isEmpty()) {
        MixedFiles(onClose, modifier)
    } else {
        ConvertOptions(
            options = options,
            onConvert = { target, quality -> model.start(options.title, files, target, ConversionOptions(quality)) },
            modifier = modifier,
            busy = starting != Starting.NotYet
        )
    }
}

/** Nothing suits all of the files. */
@Composable
internal fun MixedFiles(onClose: () -> Unit, modifier: Modifier = Modifier) = ErrorState(
    title = stringResource(R.string.convert_mixed_title),
    body = stringResource(R.string.convert_mixed_body),
    modifier = modifier.verticalScroll(rememberScrollState()),
    actionLabel = stringResource(R.string.convert_close),
    onAction = onClose
)

@Composable
internal fun rememberConvertOptions(files: List<InputFile>, note: String?): ConvertOptionsUi {
    val format = rememberValueFormatter()
    val formats = files.mapNotNull { it.format }
    val kind = formats.map(FileFormat::kind).distinct().singleOrNull()
    val size = files.map { it.size }.takeIf { null !in it }?.sumOf { it ?: 0 }?.let(format::fileSize)
    // The name keeps its own direction inside the sentence.
    val name = files.singleOrNull()?.let { "\u2068${it.name}\u2069" }
    return ConvertOptionsUi(
        title = pluralStringResource(titleOf(kind), files.size, format.count(files.size)),
        supporting = when {
            name != null && size != null -> stringResource(R.string.convert_name_and_size, name, size)
            else -> name ?: size.orEmpty()
        },
        source = formats.distinct().singleOrNull()?.label ?: stringResource(R.string.convert_mixed_source),
        formats = targetsFor(formats),
        hasQuality = kind != MediaKind.Document,
        removesLocation = kind == MediaKind.Image,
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
