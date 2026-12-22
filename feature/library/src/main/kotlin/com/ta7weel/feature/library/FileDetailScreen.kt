package com.ta7weel.feature.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.ta7weel.core.designsystem.R as DesignR
import com.ta7weel.core.designsystem.component.FactList
import com.ta7weel.core.designsystem.component.FileNameText
import com.ta7weel.core.designsystem.component.FilePreview
import com.ta7weel.core.designsystem.component.FormatCapsule
import com.ta7weel.core.designsystem.component.QuietButton
import com.ta7weel.core.designsystem.component.ScreenLayout
import com.ta7weel.core.designsystem.theme.Sizes
import com.ta7weel.core.designsystem.theme.Spacing

/** One finished file. [onBack] is null when the library stays visible beside it. */
@Composable
fun FileDetailScreen(
    file: FileUi,
    onBack: (() -> Unit)?,
    onAction: (FileAction) -> Unit,
    modifier: Modifier = Modifier
) {
    ScreenLayout(stringResource(R.string.library_detail_title), modifier, onBack = onBack) {
        Column(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .widthIn(max = Sizes.readableWidth)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.screen)
                .padding(bottom = Spacing.xl),
            verticalArrangement = Arrangement.spacedBy(Spacing.l)
        ) {
            FilePreview(file.kind, Modifier.fillMaxWidth().aspectRatio(1.6f))
            FileNameText(file.name, MaterialTheme.typography.titleLarge)
            FormatCapsule(file.source, file.format)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                verticalArrangement = Arrangement.spacedBy(Spacing.s)
            ) {
                QuietButton(
                    stringResource(R.string.library_open),
                    { onAction(FileAction.Open) },
                    icon = DesignR.drawable.ic_open
                )
                QuietButton(
                    stringResource(R.string.library_share),
                    { onAction(FileAction.Share) },
                    icon = DesignR.drawable.ic_share
                )
                QuietButton(
                    stringResource(R.string.library_convert_again),
                    { onAction(FileAction.ConvertAgain) },
                    icon = DesignR.drawable.ic_convert
                )
                QuietButton(
                    stringResource(R.string.library_delete),
                    { onAction(FileAction.Delete) },
                    icon = DesignR.drawable.ic_delete
                )
            }
            FactList(file.facts)
        }
    }
}
