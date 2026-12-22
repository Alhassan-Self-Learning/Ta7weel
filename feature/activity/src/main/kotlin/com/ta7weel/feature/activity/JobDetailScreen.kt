package com.ta7weel.feature.activity

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.ta7weel.core.designsystem.component.CapsuleSize
import com.ta7weel.core.designsystem.component.ConversionProgress
import com.ta7weel.core.designsystem.component.FactList
import com.ta7weel.core.designsystem.component.FileNameText
import com.ta7weel.core.designsystem.component.FormatCapsule
import com.ta7weel.core.designsystem.component.JobRowStatus
import com.ta7weel.core.designsystem.component.JobStatusText
import com.ta7weel.core.designsystem.component.QuietButton
import com.ta7weel.core.designsystem.component.ScreenLayout
import com.ta7weel.core.designsystem.theme.Sizes
import com.ta7weel.core.designsystem.theme.Spacing

/** One job in full. [onBack] is null when the list stays visible beside it. */
@Composable
fun JobDetailScreen(job: JobUi, onBack: (() -> Unit)?, onAction: (JobAction) -> Unit, modifier: Modifier = Modifier) {
    ScreenLayout(stringResource(R.string.activity_detail_title), modifier, onBack = onBack) {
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
            FileNameText(job.title, MaterialTheme.typography.titleLarge)
            FormatCapsule(job.source, job.target, done = job.status is JobRowStatus.Done, size = CapsuleSize.Large)
            JobStatusText(job.status)
            (job.status as? JobRowStatus.Running)?.let { ConversionProgress(it.percent) }
            job.note?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            if (job.actions.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                    verticalArrangement = Arrangement.spacedBy(Spacing.s)
                ) {
                    job.actions.forEach { QuietButton(stringResource(it.label), { onAction(it) }, icon = it.icon) }
                }
            }
            FactList(job.facts)
        }
    }
}
