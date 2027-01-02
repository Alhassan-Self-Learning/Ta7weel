package com.ta7weel.feature.intake

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.ta7weel.core.designsystem.component.EmptyState
import com.ta7weel.core.designsystem.component.ErrorState
import com.ta7weel.core.designsystem.component.LoadingState
import com.ta7weel.core.designsystem.format.rememberValueFormatter
import com.ta7weel.core.designsystem.theme.Spacing

/**
 * The inside of the sheet that opens for everything the user hands to Ta7weel, from the share menu as well as
 * from the app itself. [convert] shows the choices for files, with a note about files that are left out, and
 * [download] the ones for a link that may be downloaded. [page] shows what the browser found, and only the app itself
 * has a browser.
 */
@Composable
fun IntakeSheet(
    state: IntakeState,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    page: @Composable (IntakeState.Page) -> Unit = {},
    download: @Composable (IntakeState.Download) -> Unit,
    convert: @Composable (IntakeState.Files, note: String?) -> Unit
) {
    Box(modifier) {
        when (state) {
            IntakeState.Empty -> Reading(null)

            is IntakeState.Reading -> Reading(state.files)

            is IntakeState.Files -> convert(state, leftOutNote(state.leftOut))

            is IntakeState.HandOff -> HandOffSheet(state.platform, state.link, onClose, reason = state.reason)

            is IntakeState.Download -> download(state)

            is IntakeState.Page -> page(state)

            is IntakeState.SwitchedOff -> state.platform.name(language()).let {
                Message(
                    stringResource(R.string.intake_off_title, it),
                    stringResource(R.string.intake_off_body, it),
                    onClose
                )
            }

            is IntakeState.Refused -> Problem(state, onClose)
        }
    }
}

/** The one on screen, as [com.ta7weel.source.api.Platform] wants it. */
@Composable
internal fun language() = LocalConfiguration.current.locales[0].language

@Composable
private fun leftOutNote(count: Int): String? = if (count == 0) {
    null
} else {
    pluralStringResource(R.plurals.intake_left_out, count, rememberValueFormatter().count(count))
}

@Composable
private fun Reading(files: Int?) {
    Waiting(
        if (files == null) {
            stringResource(R.string.intake_reading_link)
        } else {
            pluralStringResource(R.plurals.intake_reading_files, files, rememberValueFormatter().count(files))
        }
    )
}

/** Something that takes a moment. */
@Composable
internal fun Waiting(title: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(bottom = Spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(Spacing.xl)
    ) {
        Text(
            title,
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(horizontal = Spacing.xl).semantics { heading() }
        )
        LoadingState(Modifier.padding(horizontal = Spacing.s), rows = 2)
    }
}

@Composable
private fun Message(title: String, body: String, onClose: () -> Unit) {
    Box(Modifier.verticalScroll(rememberScrollState())) {
        EmptyState(title, body, actionLabel = stringResource(R.string.intake_close), onAction = onClose)
    }
}

@Composable
private fun Problem(refused: IntakeState.Refused, onClose: () -> Unit) {
    val (title, body) = when (refused.problem) {
        IntakeProblem.UnreadableFiles ->
            pluralStringResource(R.plurals.intake_unreadable_title, refused.files) to R.string.intake_unreadable_body

        IntakeProblem.UnsupportedFiles ->
            pluralStringResource(R.plurals.intake_unsupported_title, refused.files) to R.string.intake_unsupported_body

        IntakeProblem.BrokenLink -> stringResource(R.string.intake_broken_title) to R.string.intake_broken_body

        IntakeProblem.NoLink -> stringResource(R.string.intake_no_link_title) to R.string.intake_no_link_body

        IntakeProblem.PrivateNetwork -> stringResource(R.string.intake_private_title) to R.string.intake_private_body

        IntakeProblem.NothingReceived -> stringResource(R.string.intake_nothing_title) to R.string.intake_nothing_body
    }
    Box(Modifier.verticalScroll(rememberScrollState())) {
        ErrorState(
            title,
            stringResource(body),
            actionLabel = stringResource(R.string.intake_close),
            onAction = onClose
        )
    }
}
