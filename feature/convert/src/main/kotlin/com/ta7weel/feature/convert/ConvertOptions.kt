package com.ta7weel.feature.convert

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
import com.ta7weel.core.designsystem.component.MainButton
import com.ta7weel.core.designsystem.component.Notice
import com.ta7weel.core.designsystem.component.OptionChip
import com.ta7weel.core.designsystem.component.SectionTitle
import com.ta7weel.core.designsystem.component.SheetLayout
import com.ta7weel.core.designsystem.theme.Spacing
import com.ta7weel.core.model.FileFormat

/** What to convert the chosen files to. Sits in a bottom sheet on a phone and in the second pane on a tablet. */
@Composable
internal fun ConvertOptions(
    options: ConvertOptionsUi,
    onConvert: (FileFormat, Quality?) -> Unit,
    modifier: Modifier = Modifier,
    busy: Boolean = false
) {
    // Other files can offer other formats, and then the choice starts again.
    var format by rememberSaveable(options.formats) { mutableStateOf(options.formats.first()) }
    var quality by rememberSaveable { mutableStateOf(Quality.High) }
    SheetLayout(
        title = options.title,
        supporting = options.supporting,
        modifier = modifier,
        action = {
            MainButton(
                stringResource(R.string.convert_action),
                onClick = { onConvert(format, quality.takeIf { options.hasQuality }) },
                modifier = Modifier.fillMaxWidth(),
                enabled = !busy
            )
        }
    ) {
        if (options.note != null) Notice(options.note, DesignR.drawable.ic_document)
        FormatCapsule(options.source, format.label, size = CapsuleSize.Large)
        Choices(R.string.convert_to, options.formats, format, { it.label }) { format = it }
        if (options.hasQuality) {
            Choices(R.string.convert_quality, Quality.entries, quality, { stringResource(it.label) }) { quality = it }
        }
        if (options.removesLocation) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(painterResource(DesignR.drawable.ic_location_off), contentDescription = null, Modifier.size(20.dp))
                Text(stringResource(R.string.convert_location), style = MaterialTheme.typography.bodyMedium)
            }
        }
        // Leaves with Stage 5, which brings the first real conversion.
        Text(
            stringResource(R.string.convert_only_a_test),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private val Quality.label: Int
    @StringRes get() = when (this) {
        Quality.High -> R.string.convert_quality_high
        Quality.Balanced -> R.string.convert_quality_balanced
        Quality.Small -> R.string.convert_quality_small
    }

@Composable
private fun <T> Choices(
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
