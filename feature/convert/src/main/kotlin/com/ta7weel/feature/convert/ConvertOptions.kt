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
import androidx.compose.runtime.mutableIntStateOf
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
import com.ta7weel.core.designsystem.component.OptionChip
import com.ta7weel.core.designsystem.component.SectionTitle
import com.ta7weel.core.designsystem.component.SheetLayout
import com.ta7weel.core.designsystem.theme.Spacing

/** What to convert the chosen files to. Sits in a bottom sheet on a phone and in the second pane on a tablet. */
@Composable
fun ConvertOptions(options: ConvertOptionsUi, onConvert: () -> Unit, modifier: Modifier = Modifier) {
    var format by rememberSaveable { mutableIntStateOf(0) }
    var quality by rememberSaveable { mutableIntStateOf(0) }
    SheetLayout(
        title = options.title,
        supporting = options.supporting,
        modifier = modifier,
        action = { MainButton(stringResource(R.string.convert_action), onConvert, Modifier.fillMaxWidth()) }
    ) {
        FormatCapsule(options.source, options.formats[format], size = CapsuleSize.Large)
        Choices(R.string.convert_to, options.formats, format, onSelect = { format = it })
        Choices(R.string.convert_quality, options.qualities, quality, onSelect = { quality = it })
        Row(
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(painterResource(DesignR.drawable.ic_location_off), contentDescription = null, Modifier.size(20.dp))
            Text(stringResource(R.string.convert_location), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun Choices(@StringRes title: Int, labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        SectionTitle(stringResource(title))
        FlowRow(
            modifier = Modifier.selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
            verticalArrangement = Arrangement.spacedBy(Spacing.s)
        ) {
            labels.forEachIndexed { index, label -> OptionChip(label, index == selected, { onSelect(index) }) }
        }
    }
}
