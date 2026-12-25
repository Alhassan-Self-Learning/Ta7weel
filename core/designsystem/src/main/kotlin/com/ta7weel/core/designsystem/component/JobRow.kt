package com.ta7weel.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import com.ta7weel.core.designsystem.R
import com.ta7weel.core.designsystem.format.rememberValueFormatter
import com.ta7weel.core.designsystem.theme.Sizes
import com.ta7weel.core.designsystem.theme.Spacing

/** How a job looks in a row. The text is ready to show, in the language on screen. */
@Immutable
sealed interface JobRowStatus {
    /** [percent] is null while the real figure is unknown. [detail] then says what the step is doing. */
    data class Running(val percent: Int?, val detail: String) : JobRowStatus

    data class Waiting(val reason: String) : JobRowStatus

    data class Paused(val percent: Int, val detail: String) : JobRowStatus

    data class Done(val detail: String) : JobRowStatus

    data class Failed(val reason: String) : JobRowStatus

    data class Cancelled(val detail: String) : JobRowStatus
}

/** The one action a row offers. With an [icon] it is a round button, and [label] is read aloud. */
@Immutable
data class RowAction(val label: String, @param:DrawableRes val icon: Int? = null, val onClick: () -> Unit)

/** Live jobs sit on a raised surface. Finished ones lie flat, so the eye finds what is still moving. */
@Composable
fun JobRow(
    title: String,
    source: String,
    target: String,
    status: JobRowStatus,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    action: RowAction? = null,
    /** While rows are being ticked, whether this one is. The tick takes the place of the [action]. */
    ticked: Boolean? = null,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null
) {
    val live = status is JobRowStatus.Running || status is JobRowStatus.Waiting || status is JobRowStatus.Paused
    val container = when {
        ticked ?: selected -> MaterialTheme.colorScheme.secondaryContainer
        live -> MaterialTheme.colorScheme.surfaceBright
        else -> Color.Transparent
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = container,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .tickable(ticked, selected, onClick, onLongClick, onLongClickLabel)
                .padding(horizontal = Spacing.l, vertical = Spacing.s),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs)
        ) {
            Row(
                modifier = Modifier.heightIn(min = Sizes.touch),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.s)
            ) {
                FileNameText(title, MaterialTheme.typography.titleMedium, Modifier.weight(1f))
                if (ticked != null) {
                    Box(Modifier.size(Sizes.touch), contentAlignment = Alignment.Center) { Tick(ticked) }
                } else if (action?.icon != null) {
                    RoundButton(action.icon, action.label, action.onClick)
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.m),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                itemVerticalAlignment = Alignment.CenterVertically
            ) {
                FormatCapsule(source, target, done = status is JobRowStatus.Done)
                JobStatusText(status)
            }
            when (status) {
                is JobRowStatus.Running ->
                    ConversionProgress(status.percent, Modifier.padding(top = Spacing.s, bottom = Spacing.s))

                is JobRowStatus.Paused ->
                    ConversionProgress(status.percent, Modifier.padding(top = Spacing.s, bottom = Spacing.s))

                else -> Unit
            }
            if (ticked == null && action != null && action.icon == null) {
                InlineButton(action.label, action.onClick)
            }
        }
    }
}

/** Where a job stands, in one line. */
@Composable
fun JobStatusText(status: JobRowStatus, modifier: Modifier = Modifier) {
    when (status) {
        is JobRowStatus.Running -> ProgressText(status.percent, status.detail, announce = true, modifier)
        is JobRowStatus.Paused -> ProgressText(status.percent, status.detail, announce = false, modifier)
        is JobRowStatus.Waiting -> PlainStatus(status.reason, modifier)
        is JobRowStatus.Done -> PlainStatus(status.detail, modifier)
        is JobRowStatus.Cancelled -> PlainStatus(status.detail, modifier)
        is JobRowStatus.Failed -> PlainStatus(status.reason, modifier, MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun PlainStatus(text: String, modifier: Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(text, modifier, color = color, style = MaterialTheme.typography.bodyMedium)
}

/** Shows every change, but gives TalkBack only each quarter, so it does not talk without pause. */
@Composable
private fun ProgressText(percent: Int?, detail: String, announce: Boolean, modifier: Modifier) {
    val format = rememberValueFormatter()
    val spoken = if (percent == null) {
        detail
    } else {
        stringResource(R.string.ds_progress_spoken, format.percent(announcedPercent(percent)))
    }
    FlowRow(
        modifier = modifier.clearAndSetSemantics {
            contentDescription = spoken
            if (announce) liveRegion = LiveRegionMode.Polite
        },
        horizontalArrangement = Arrangement.spacedBy(Spacing.s)
    ) {
        if (percent != null) {
            Text(format.percent(percent), style = MaterialTheme.typography.titleSmall)
        }
        Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
}

/** The last quarter reached: 0, 25, 50, 75 or 100. */
internal fun announcedPercent(percent: Int): Int = percent.coerceIn(0, 100) / 25 * 25
