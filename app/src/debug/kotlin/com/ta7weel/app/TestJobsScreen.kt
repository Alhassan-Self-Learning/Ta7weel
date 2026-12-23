package com.ta7weel.app

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import com.ta7weel.core.designsystem.component.MainButton
import com.ta7weel.core.designsystem.component.OptionChip
import com.ta7weel.core.designsystem.component.QuietButton
import com.ta7weel.core.designsystem.component.ScreenLayout
import com.ta7weel.core.designsystem.component.SectionTitle
import com.ta7weel.core.designsystem.format.rememberValueFormatter
import com.ta7weel.core.designsystem.theme.Sizes
import com.ta7weel.core.designsystem.theme.Spacing
import com.ta7weel.core.model.JobKind

private val minuteChoices = listOf(1, 5, 30)
private val countChoices = listOf(1, 3, 10)
private const val LONGEST_MINUTES = 24 * 60

/** Chooses what the made-up jobs do. */
@Composable
fun TestJobsScreen(
    onBack: () -> Unit,
    onStart: (TestJobs) -> Unit,
    onFillLibrary: () -> Unit = {},
    onEmptyLibrary: () -> Unit = {}
) {
    var kind by rememberSaveable { mutableStateOf(JobKind.Conversion) }
    var minutes by rememberSaveable { mutableStateOf(minuteChoices.first().toString()) }
    var count by rememberSaveable { mutableIntStateOf(1) }
    var ending by rememberSaveable { mutableStateOf(TestJobs.Ending.Good) }
    val chosen = minutes.toIntOrNull()?.takeIf { it in 1..LONGEST_MINUTES }
    val format = rememberValueFormatter()
    Surface {
        ScreenLayout(stringResource(R.string.test_jobs_title), onBack = onBack) {
            Column(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .widthIn(max = Sizes.readableWidth)
                    .fillMaxWidth()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = Spacing.screen)
                    .padding(bottom = Spacing.xl),
                verticalArrangement = Arrangement.spacedBy(Spacing.l)
            ) {
                Text(stringResource(R.string.test_jobs_body), style = MaterialTheme.typography.bodyMedium)
                Choices(R.string.test_jobs_kind, JobKind.entries, kind, { stringResource(it.label) }) { kind = it }
                Choices(
                    R.string.test_jobs_length,
                    minuteChoices,
                    chosen,
                    { pluralStringResource(R.plurals.test_jobs_minutes, it, format.count(it)) }
                ) { minutes = it.toString() }
                OutlinedTextField(
                    value = minutes,
                    onValueChange = { minutes = it },
                    label = { Text(stringResource(R.string.test_jobs_custom)) },
                    isError = chosen == null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                Choices(R.string.test_jobs_count, countChoices, count, { format.count(it) }) { count = it }
                Choices(R.string.test_jobs_ending, TestJobs.Ending.entries, ending, { stringResource(it.label) }) {
                    ending = it
                }
                MainButton(
                    stringResource(R.string.test_jobs_start),
                    onClick = { chosen?.let { onStart(TestJobs(kind, it * 60, count, ending)) } },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = chosen != null
                )
                SectionTitle(stringResource(R.string.test_library))
                Text(stringResource(R.string.test_library_body), style = MaterialTheme.typography.bodyMedium)
                QuietButton(stringResource(R.string.test_library_fill), onFillLibrary)
                QuietButton(stringResource(R.string.test_library_empty), onEmptyLibrary)
            }
        }
    }
}

private val JobKind.label: Int
    @StringRes get() = when (this) {
        JobKind.Conversion -> R.string.test_jobs_conversion
        JobKind.Download -> R.string.test_jobs_download
    }

private val TestJobs.Ending.label: Int
    @StringRes get() = when (this) {
        TestJobs.Ending.Good -> R.string.test_jobs_ending_good
        TestJobs.Ending.Fails -> R.string.test_jobs_ending_fails
        TestJobs.Ending.Reconnects -> R.string.test_jobs_ending_reconnects
    }

@Composable
private fun <T> Choices(
    @StringRes title: Int,
    options: List<T>,
    selected: T?,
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
