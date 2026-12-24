package com.ta7weel.feature.convert

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.ta7weel.core.designsystem.R as DesignR
import com.ta7weel.core.designsystem.component.Notice
import com.ta7weel.core.designsystem.component.QuietButton
import com.ta7weel.core.designsystem.component.SwitchRow
import com.ta7weel.core.designsystem.format.rememberValueFormatter
import com.ta7weel.core.designsystem.theme.Spacing
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.MediaKind
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.Kept
import kotlin.math.min

/** What most people change about a video or sound. [playback] is null when there is no single file to play. */
@Composable
internal fun MediaOptions(
    choices: Choices.Ready,
    playback: (@Composable () -> Playback)?,
    onChange: (ConversionOptions) -> Unit
) {
    val target = choices.selection.target
    val options = choices.selection.options
    if (target.kind == MediaKind.Video) {
        Options(
            R.string.convert_resolution,
            withCurrent(resolutionsFor(choices), options.shortestSide),
            options.shortestSide,
            { side -> side?.let { "${it}p" } ?: stringResource(R.string.convert_original) }
        ) { onChange(options.copy(shortestSide = it)) }
    }
    val media = choices.media
    if (playback != null && media?.canTrim == true && (media.durationMs ?: 0) > 2 * SHORTEST_MS) {
        var open by rememberSaveable { mutableStateOf(options.trim != null) }
        if (open) {
            TrimPanel(media, options.trim, playback(), { onChange(options.copy(trim = it)) })
        } else {
            QuietButton(stringResource(R.string.convert_trim_open), { open = true })
        }
    }
    if (target.kind == MediaKind.Video && media?.hasSound != false) {
        SwitchRow(
            stringResource(R.string.convert_mute),
            stringResource(R.string.convert_mute_body),
            options.mute,
            { onChange(options.copy(mute = it)) }
        )
    }
}

/** For a GIF and a WebP that moves, out of a video or of several pictures. */
@Composable
internal fun MovingOptions(choices: Choices.Ready, onChange: (ConversionOptions) -> Unit) {
    val options = choices.selection.options
    val format = rememberValueFormatter()
    if (choices.canMove && choices.selection.target == FileFormat.WebP) {
        Options(
            R.string.convert_files_made,
            listOf(false, true),
            options.moving,
            { stringResource(if (it) R.string.convert_one_moving else R.string.convert_one_each_photo) }
        ) { onChange(options.copy(moving = it)) }
        if (!options.moving) return
    }
    Options(
        R.string.convert_longest_side,
        (movingSides + listOfNotNull(options.longestSide)).distinct().sorted(),
        options.longestSide ?: USUAL_SIDE,
        { stringResource(R.string.convert_pixels, format.count(it)) }
    ) { onChange(options.copy(longestSide = it)) }
    if (choices.joinsMoving) {
        Options(
            R.string.convert_picture_time,
            (pictureTimes + options.pictureMs).distinct().sorted(),
            options.pictureMs,
            { stringResource(R.string.convert_seconds, format.decimal(it / 1000.0)) }
        ) { onChange(options.copy(pictureMs = it)) }
    } else {
        Options(
            R.string.convert_frame_rate,
            (frameRates + listOfNotNull(options.framesPerSecond)).distinct().sorted(),
            options.framesPerSecond ?: USUAL_RATE,
            { format.count(it) }
        ) { onChange(options.copy(framesPerSecond = it)) }
    }
    val lengthMs = options.trim?.let { trim -> (trim.endMs ?: choices.media?.durationMs)?.minus(trim.startMs) }
        ?: choices.media?.durationMs ?: 0
    if (lengthMs > LONG_MS) Notice(stringResource(R.string.convert_moving_large), DesignR.drawable.ic_video)
}

private val movingSides = listOf(240, 320, 480, 720)
private val frameRates = listOf(10, 15, 25)
private val pictureTimes = listOf(200, 500, 1000, 2000)

/** What the engine takes when nothing was chosen. */
private const val USUAL_SIDE = 480
private const val USUAL_RATE = 15

/** From here on a GIF is larger than most people expect. */
private const val LONG_MS = 20_000L

/** Larger ones than the video itself would change nothing. */
private fun resolutionsFor(choices: Choices.Ready): List<Int?> {
    val side = choices.media?.let { min(it.width, it.height) } ?: Int.MAX_VALUE
    return listOf(null) + listOf(2160, 1080, 720, 480).filter { it < side }
}

/** The rarer choices, behind "More options". */
@Composable
internal fun MoreVideoOptions(choices: Choices.Ready, onChange: (ConversionOptions) -> Unit) {
    val options = choices.selection.options
    val format = rememberValueFormatter()
    Options(
        R.string.convert_largest_file,
        withCurrent(videoSizes, options.maxBytes),
        options.maxBytes,
        { bytes -> bytes?.let(format::fileSize) ?: stringResource(R.string.convert_no_limit) }
    ) { onChange(options.copy(maxBytes = it)) }
    val codecs = (choices.videoCodecs + listOfNotNull(options.videoCodec)).distinct().sorted()
    if (codecs.size > 1) {
        Options(
            R.string.convert_codec,
            listOf(null) + codecs,
            options.videoCodec,
            { it?.label ?: stringResource(R.string.convert_codec_automatic) }
        ) { onChange(options.copy(videoCodec = it)) }
        Text(stringResource(R.string.convert_codec_body), style = MaterialTheme.typography.bodyMedium)
    }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        if (choices.hdr) {
            SwitchRow(
                stringResource(R.string.convert_keep_hdr),
                stringResource(R.string.convert_keep_hdr_body),
                options.keepHdr,
                { onChange(options.copy(keepHdr = it)) }
            )
        }
        SwitchRow(
            stringResource(R.string.convert_keep_location),
            stringResource(R.string.convert_keep_location_video),
            options.keepLocation,
            { onChange(options.copy(keepLocation = it)) }
        )
        SwitchRow(
            stringResource(R.string.convert_keep_date),
            stringResource(R.string.convert_keep_date_body),
            options.keepDetails,
            { onChange(options.copy(keepDetails = it)) }
        )
    }
}

/** How large the result gets, and whether it gets worse. */
@Composable
internal fun EstimateText(choices: Choices.Ready) {
    val estimate = choices.estimate ?: return
    val size = rememberValueFormatter().fileSize(estimate.bytes)
    Text(
        stringResource(
            when {
                estimate.losesQuality -> R.string.convert_estimate_encoded
                choices.selection.target == FileFormat.Wav -> R.string.convert_estimate_samples
                else -> R.string.convert_estimate_copied
            },
            size
        ),
        style = MaterialTheme.typography.bodyMedium
    )
}

/** What happens to colours, titles, place and date. */
@Composable
internal fun MediaDetails(choices: Choices.Ready) {
    val options = choices.selection.options
    val style = MaterialTheme.typography.bodyMedium
    if (choices.selection.target.kind == MediaKind.Video) {
        if (choices.hdr && !options.keepHdr) Text(stringResource(R.string.convert_hdr_standard), style = style)
        Details(
            options.keepLocation,
            when {
                options.keepLocation && options.keepDetails -> R.string.convert_video_details_all
                options.keepLocation -> R.string.convert_video_details_location
                options.keepDetails -> R.string.convert_video_details_date
                else -> R.string.convert_video_details_none
            }
        )
    } else if (choices.sources.any { it.kind == MediaKind.Audio }) {
        Text(
            stringResource(
                when (choices.kept[choices.selection.target]) {
                    Kept.TitleAndCover -> R.string.convert_tags_kept
                    Kept.Title -> R.string.convert_tags_without_cover
                    else -> R.string.convert_no_tags
                }
            ),
            style = style
        )
    }
}

private val videoSizes = listOf(null, 100_000_000L, 50_000_000L, 25_000_000L, 16_000_000L, 8_000_000L)
