package com.ta7weel.feature.convert

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ta7weel.core.designsystem.R as DesignR
import com.ta7weel.core.designsystem.component.CapsuleSize
import com.ta7weel.core.designsystem.component.FormatCapsule
import com.ta7weel.core.designsystem.component.LoadingState
import com.ta7weel.core.designsystem.component.MainButton
import com.ta7weel.core.designsystem.component.Notice
import com.ta7weel.core.designsystem.component.OptionChip
import com.ta7weel.core.designsystem.component.QuietButton
import com.ta7weel.core.designsystem.component.SectionTitle
import com.ta7weel.core.designsystem.component.SheetLayout
import com.ta7weel.core.designsystem.component.SwitchRow
import com.ta7weel.core.designsystem.format.rememberValueFormatter
import com.ta7weel.core.designsystem.theme.Spacing
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.MediaKind
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.DocumentOptions
import com.ta7weel.engine.api.Quality
import com.ta7weel.engine.api.Turn

/** What to convert the chosen files to. Sits in a bottom sheet on a phone and in the second pane on a tablet. */
@Composable
internal fun ConvertOptions(
    files: FilesUi,
    choices: Choices.Ready,
    actions: ConvertActions,
    modifier: Modifier = Modifier,
    busy: Boolean = false,
    playback: (@Composable () -> Playback)? = null
) {
    val selection = choices.selection
    val options = selection.options
    fun change(new: ConversionOptions) = actions.onChoose(selection.copy(options = new))
    val isMedia = choices.sources.any { it.kind == MediaKind.Video || it.kind == MediaKind.Audio }
    var arranging by rememberSaveable { mutableStateOf(false) }
    val document = choices.document
    if (arranging && document != null && choices.showsPages) {
        BackHandler { arranging = false }
        ArrangePages(
            document.pages,
            canStartFiles = selection.target == FileFormat.Pdf && !options.document.everyPage,
            onChange = actions.onArrange,
            picture = actions.picture,
            onDone = { arranging = false },
            modifier = modifier
        )
        return
    }
    // Whatever a preset or the last time set is never hidden.
    var more by rememberSaveable { mutableStateOf(options.hasMore(isMedia)) }
    SheetLayout(
        title = files.title,
        supporting = files.supporting,
        modifier = modifier,
        action = {
            MainButton(
                stringResource(R.string.convert_action),
                onClick = actions.onConvert,
                modifier = Modifier.fillMaxWidth(),
                enabled = !busy && choices.canStart
            )
        }
    ) {
        if (files.note != null) Notice(files.note, DesignR.drawable.ic_document)
        if (choices.moving && !choices.joinsMoving && selection.target != FileFormat.Mp4) {
            Notice(stringResource(R.string.convert_moving), DesignR.drawable.ic_image)
        }
        choices.textOnly?.let { Notice(stringResource(it), DesignR.drawable.ic_document) }
        FormatCapsule(files.source, selection.target.label, size = CapsuleSize.Large)
        Options(R.string.convert_to, choices.targets, selection.target, { it.label }) {
            actions.onChoose(selection.copy(target = it))
        }
        val ready = !choices.isAboutPages || document == null || document.isReadyFor(selection.target)
        if (document != null && choices.isAboutPages) DocumentNotices(document, selection.target, actions.onUnlock)
        if (!ready) return@SheetLayout
        // A size limit of a picture or video decides the quality.
        val limited = choices.relevant().options.maxBytes != null &&
            (choices.isAboutPictures || selection.target.kind == MediaKind.Video)
        if (choices.hasQuality() && !limited) {
            Options(R.string.convert_quality, Quality.entries, options.quality, { stringResource(it.label) }) {
                change(options.copy(quality = it))
            }
        }
        if (isMedia) MediaOptions(choices, playback, ::change)
        if ((choices.canMove && choices.isAboutPictures) || choices.isMoving) MovingOptions(choices, ::change)
        when {
            // Everything there is to choose is on the screen already.
            choices.isMoving || (!isMedia && selection.target.kind == MediaKind.Video) ->
                PresetButtons(choices.preset, actions)

            choices.isAboutPages -> {
                DocumentChoices(choices, { change(options.copy(document = it)) }, { arranging = true })
                PresetButtons(choices.preset, actions)
            }

            more -> {
                when {
                    !isMedia -> MorePictureOptions(options, ::change)
                    selection.target.kind == MediaKind.Video -> MoreVideoOptions(choices, ::change)
                }
                PresetButtons(choices.preset, actions)
            }

            else -> QuietButton(stringResource(R.string.convert_more), { more = true })
        }
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            EstimateText(choices)
            when {
                choices.isMoving -> PictureDetails(ConversionOptions())

                isMedia -> MediaDetails(choices)

                choices.isAboutPictures -> PictureDetails(options)

                // Whatever the switches say, a PDF gets nothing but the picture.
                choices.sources.any { it.kind == MediaKind.Image } -> PictureDetails(ConversionOptions())
            }
            if ((selection.target !in keepsTransparency || choices.isMoving) &&
                choices.sources.any { it in seeThrough }
            ) {
                Text(stringResource(R.string.convert_white), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** The title is there at once, and the choices follow. */
@Composable
internal fun ConvertLoading(files: FilesUi, modifier: Modifier = Modifier) = SheetLayout(
    title = files.title,
    supporting = files.supporting,
    modifier = modifier,
    action = {}
) { LoadingState(rows = 2) }

/** Something is chosen that only the part behind "More options" shows. */
private fun ConversionOptions.hasMore(isMedia: Boolean): Boolean {
    val shown = copy(quality = Quality.High, document = DocumentOptions())
    return if (isMedia) {
        shown.copy(shortestSide = null, longestSide = null, framesPerSecond = null, mute = false, trim = null) !=
            ConversionOptions()
    } else {
        shown != ConversionOptions()
    }
}

@Composable
private fun MorePictureOptions(options: ConversionOptions, onChange: (ConversionOptions) -> Unit) {
    val format = rememberValueFormatter()
    Options(
        R.string.convert_longest_side,
        withCurrent(sides, options.longestSide),
        options.longestSide,
        { side ->
            side?.let { stringResource(R.string.convert_pixels, format.count(it)) }
                ?: stringResource(R.string.convert_original)
        }
    ) { onChange(options.copy(longestSide = it)) }
    Options(
        R.string.convert_largest_file,
        withCurrent(fileSizes, options.maxBytes),
        options.maxBytes,
        { bytes -> bytes?.let(format::fileSize) ?: stringResource(R.string.convert_no_limit) }
    ) { onChange(options.copy(maxBytes = it)) }
    Options(R.string.convert_turn, Turn.entries, options.turn, { stringResource(it.label) }) {
        onChange(options.copy(turn = it))
    }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        SwitchRow(
            stringResource(R.string.convert_keep_location),
            stringResource(R.string.convert_keep_location_body),
            options.keepLocation,
            { onChange(options.copy(keepLocation = it)) }
        )
        SwitchRow(
            stringResource(R.string.convert_keep_details),
            stringResource(R.string.convert_keep_details_body),
            options.keepDetails,
            { onChange(options.copy(keepDetails = it)) }
        )
    }
}

/** Saves the choices, or deletes the user's own preset that they came from. */
@Composable
private fun PresetButtons(preset: Preset?, actions: ConvertActions) {
    if (preset?.name != null) {
        QuietButton(
            stringResource(R.string.convert_delete_preset, "\u2068${preset.name}\u2069"),
            actions.onDeletePreset,
            icon = DesignR.drawable.ic_delete
        )
    } else {
        var naming by rememberSaveable { mutableStateOf(false) }
        QuietButton(stringResource(R.string.convert_save_preset), { naming = true })
        if (naming) {
            PresetNameDialog(
                onSave = {
                    naming = false
                    actions.onSavePreset(it)
                },
                onCancel = { naming = false }
            )
        }
    }
}

/** Says in every case what happens to the place, the date and the camera. */
@Composable
private fun PictureDetails(options: ConversionOptions) = Details(
    options.keepLocation,
    when {
        options.keepLocation && options.keepDetails -> R.string.convert_details_all
        options.keepLocation -> R.string.convert_details_location
        options.keepDetails -> R.string.convert_details_camera
        else -> R.string.convert_details_none
    }
)

@Composable
internal fun Details(keepsLocation: Boolean, @StringRes text: Int) = Row(
    horizontalArrangement = Arrangement.spacedBy(Spacing.s),
    verticalAlignment = Alignment.CenterVertically
) {
    val icon = if (keepsLocation) DesignR.drawable.ic_location else DesignR.drawable.ic_location_off
    Icon(painterResource(icon), contentDescription = null, Modifier.size(20.dp))
    Text(stringResource(text), style = MaterialTheme.typography.bodyMedium)
}

private val sides = listOf(null, 3840, 2560, 1600, 1080)
private val fileSizes = listOf(null, 2_000_000L, 1_000_000L, 500_000L, 200_000L)

/** A preset can hold a value that is not in the list. */
internal fun <T : Comparable<T>> withCurrent(values: List<T?>, current: T?): List<T?> = if (current in
    values
) {
    values
} else {
    listOf(null) + (values.filterNotNull() + listOfNotNull(current)).sortedDescending()
}

private val Quality.label: Int
    @StringRes get() = when (this) {
        Quality.High -> R.string.convert_quality_high
        Quality.Balanced -> R.string.convert_quality_balanced
        Quality.Small -> R.string.convert_quality_small
    }

private val Turn.label: Int
    @StringRes get() = when (this) {
        Turn.None -> R.string.convert_turn_none
        Turn.Right -> R.string.convert_turn_right
        Turn.Half -> R.string.convert_turn_half
        Turn.Left -> R.string.convert_turn_left
    }

@Composable
internal fun <T> Options(
    @StringRes title: Int,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        SectionTitle(stringResource(title))
        FlowRow(
            modifier = Modifier.selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
            verticalArrangement = Arrangement.spacedBy(Spacing.s)
        ) {
            options.forEach { OptionChip(label(it), it == selected, { onSelect(it) }) }
        }
    }
}
