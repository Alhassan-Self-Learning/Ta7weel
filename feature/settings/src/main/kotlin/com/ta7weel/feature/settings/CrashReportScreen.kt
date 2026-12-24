package com.ta7weel.feature.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.LayoutDirection
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.ta7weel.core.designsystem.R as DesignR
import com.ta7weel.core.designsystem.component.DialogButton
import com.ta7weel.core.designsystem.component.EmptyState
import com.ta7weel.core.designsystem.component.QuietButton
import com.ta7weel.core.designsystem.component.ScreenLayout
import com.ta7weel.core.designsystem.format.rememberValueFormatter
import com.ta7weel.core.designsystem.theme.Sizes
import com.ta7weel.core.designsystem.theme.Spacing
import com.ta7weel.core.files.CrashReport
import com.ta7weel.core.files.CrashReports
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel
internal class CrashReportViewModel @Inject constructor(private val reports: CrashReports) : ViewModel() {
    private val current = MutableStateFlow<CrashReportState>(CrashReportState.Loading)
    val state: StateFlow<CrashReportState> = current

    init {
        viewModelScope.launch { load() }
    }

    fun delete() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { reports.delete() }
            load()
        }
    }

    private suspend fun load() {
        current.value = withContext(Dispatchers.IO) { reports.read() }?.let(CrashReportState::Saved)
            ?: CrashReportState.None
    }
}

/** Asks once after a crash. It belongs to the whole app, so it stays when the phone is turned. */
@HiltViewModel
internal class CrashQuestionViewModel @Inject constructor(private val reports: CrashReports) : ViewModel() {
    private val current = MutableStateFlow(false)
    val isOpen: StateFlow<Boolean> = current

    init {
        viewModelScope.launch { current.value = withContext(Dispatchers.IO) { reports.shouldAsk() } }
    }

    fun close() {
        current.value = false
    }
}

internal sealed interface CrashReportState {
    data object Loading : CrashReportState

    data object None : CrashReportState

    data class Saved(val report: CrashReport) : CrashReportState
}

/** Says that the app stopped last time, and leaves it to the user to look at the report. */
@Composable
fun CrashQuestion(onOpen: () -> Unit) {
    val model: CrashQuestionViewModel = hiltViewModel()
    val isOpen by model.isOpen.collectAsStateWithLifecycle()
    if (!isOpen) return
    CrashQuestionDialog(
        onOpen = {
            model.close()
            onOpen()
        },
        onClose = model::close
    )
}

@Composable
internal fun CrashQuestionDialog(onOpen: () -> Unit, onClose: () -> Unit) = AlertDialog(
    onDismissRequest = onClose,
    title = { Text(stringResource(R.string.settings_crash_question_title)) },
    text = { Text(stringResource(R.string.settings_crash_question_body)) },
    confirmButton = { DialogButton(stringResource(R.string.settings_crash_question_open), onOpen) },
    dismissButton = { DialogButton(stringResource(R.string.settings_crash_question_later), onClose) }
)

@Composable
fun CrashReportRoute(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val model: CrashReportViewModel = hiltViewModel()
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    CrashReportScreen(state, onBack, onShare = context::shareText, onDelete = model::delete, modifier)
}

@Composable
internal fun CrashReportScreen(
    state: CrashReportState,
    onBack: () -> Unit,
    onShare: (String) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    ScreenLayout(stringResource(R.string.settings_crash), modifier, onBack = onBack) {
        when (state) {
            CrashReportState.Loading -> Unit

            CrashReportState.None -> EmptyState(
                stringResource(R.string.settings_crash_none_title),
                stringResource(R.string.settings_crash_none_body)
            )

            is CrashReportState.Saved -> Column(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .widthIn(max = Sizes.readableWidth)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Spacing.screen)
                    .padding(top = Spacing.s, bottom = Spacing.xl),
                verticalArrangement = Arrangement.spacedBy(Spacing.l)
            ) {
                val day = rememberValueFormatter().day(state.report.savedAt)
                Text(stringResource(R.string.settings_crash_body, day), style = MaterialTheme.typography.bodyLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                    verticalArrangement = Arrangement.spacedBy(Spacing.s)
                ) {
                    QuietButton(
                        stringResource(R.string.settings_crash_share),
                        { onShare(state.report.text) },
                        icon = DesignR.drawable.ic_share
                    )
                    QuietButton(
                        stringResource(R.string.settings_crash_delete),
                        onDelete,
                        icon = DesignR.drawable.ic_delete
                    )
                }
                ReportText(state.report.text)
            }
        }
    }
}

/** Names of code, which are read from left to right in every language. */
@Composable
private fun ReportText(text: String) = CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
        SelectionContainer {
            Text(
                text.replace("\t", "  "),
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.fillMaxWidth().padding(Spacing.m)
            )
        }
    }
}

private fun Context.shareText(text: String) {
    val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    try {
        startActivity(Intent.createChooser(share, null))
    } catch (_: ActivityNotFoundException) {
        // A phone without any app that takes text. The report can still be copied from the screen.
    }
}
