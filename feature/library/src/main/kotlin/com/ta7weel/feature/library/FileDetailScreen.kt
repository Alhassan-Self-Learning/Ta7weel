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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.stringResource
import com.ta7weel.core.database.OutputEntity
import com.ta7weel.core.designsystem.R as DesignR
import com.ta7weel.core.designsystem.component.FactList
import com.ta7weel.core.designsystem.component.FileNameText
import com.ta7weel.core.designsystem.component.FilePreview
import com.ta7weel.core.designsystem.component.FormatCapsule
import com.ta7weel.core.designsystem.component.Notice
import com.ta7weel.core.designsystem.component.QuietButton
import com.ta7weel.core.designsystem.component.ScreenLayout
import com.ta7weel.core.designsystem.theme.Sizes
import com.ta7weel.core.designsystem.theme.Spacing

/** One finished file. [onBack] is null when the library stays visible beside it. */
@Composable
fun FileDetailScreen(
    file: OutputEntity,
    actions: List<FileAction>,
    onBack: (() -> Unit)?,
    onAction: (FileAction) -> Unit,
    modifier: Modifier = Modifier,
    picture: ImageBitmap? = null
) {
    val texts = rememberLibraryTexts()
    val words = remember(file, texts) { texts.file(file) }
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
            FilePreview(words.kind, Modifier.fillMaxWidth().aspectRatio(1.6f), picture)
            FileNameText(words.name, MaterialTheme.typography.titleLarge)
            FormatCapsule(words.source, words.format)
            if (words.missing) Notice(stringResource(R.string.library_missing_body), DesignR.drawable.ic_info)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                verticalArrangement = Arrangement.spacedBy(Spacing.s)
            ) {
                actions.forEach { QuietButton(stringResource(it.label), { onAction(it) }, icon = it.icon) }
            }
            FactList(words.facts)
        }
    }
}
