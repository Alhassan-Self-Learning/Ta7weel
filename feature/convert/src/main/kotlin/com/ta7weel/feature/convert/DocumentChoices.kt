package com.ta7weel.feature.convert

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.ta7weel.core.designsystem.R as DesignR
import com.ta7weel.core.designsystem.component.LoadingState
import com.ta7weel.core.designsystem.component.Notice
import com.ta7weel.core.designsystem.component.QuietButton
import com.ta7weel.core.designsystem.component.SectionTitle
import com.ta7weel.core.designsystem.format.rememberValueFormatter
import com.ta7weel.core.designsystem.theme.Spacing
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.MediaKind
import com.ta7weel.engine.api.DocumentOptions
import com.ta7weel.engine.api.PageDetail
import com.ta7weel.engine.api.PageMargin
import com.ta7weel.engine.api.Paper

/** What there is to choose when files become a document, or a PDF becomes something else. */
@Composable
internal fun DocumentChoices(choices: Choices.Ready, onChange: (DocumentOptions) -> Unit, onArrange: () -> Unit) {
    val options = choices.selection.options.document
    val document = choices.document
    val target = choices.selection.target
    if (choices.showsPages && document != null) Pages(document.pages, onArrange)
    if (target.kind == MediaKind.Image) {
        val format = rememberValueFormatter()
        Options(
            R.string.convert_detail,
            PageDetail.entries,
            options.detail,
            { stringResource(R.string.convert_dots, format.count(it.dotsPerInch)) }
        ) { onChange(options.copy(detail = it)) }
    }
    if (target == FileFormat.Pdf) PdfChoices(choices, options, onChange)
}

@Composable
private fun PdfChoices(choices: Choices.Ready, options: DocumentOptions, onChange: (DocumentOptions) -> Unit) {
    val document = choices.document
    val arePhotos = document?.arePhotos == true
    // One photo, or one page, has nothing to be divided.
    if (document != null && document.pages.total > 1) {
        val each = if (arePhotos) R.string.convert_one_each_photo else R.string.convert_one_each_page
        Options(
            R.string.convert_files_made,
            listOf(false, true),
            options.everyPage,
            { stringResource(if (it) each else R.string.convert_one_pdf) }
        ) { onChange(options.copy(everyPage = it)) }
    }
    val isText = document == null
    // An Office file brings its own paper and margins.
    val isLaidOut = choices.sources.all { if (isText) it in FileFormat.office else it.kind != MediaKind.Image }
    if (isLaidOut) return
    val papers = Paper.entries.filterNot { isText && it == Paper.Picture }
    // Whatever a photo was given last time, a text needs real paper.
    Options(
        R.string.convert_paper,
        papers,
        options.paper.takeIf {
            it in papers
        } ?: Paper.A4,
        { stringResource(it.label) }
    ) {
        onChange(options.copy(paper = it))
    }
    val margins = PageMargin.entries.filterNot { isText && it == PageMargin.None }
    val usual = if (isText) PageMargin.Wide else PageMargin.Narrow
    Options(
        R.string.convert_margin,
        margins,
        options.margin.takeIf {
            it in margins
        } ?: usual,
        { stringResource(it.label) }
    ) {
        onChange(options.copy(margin = it))
    }
}

@Composable
private fun Pages(pages: PageList, onArrange: () -> Unit) =
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        SectionTitle(stringResource(R.string.convert_pages))
        val format = rememberValueFormatter()
        val count = pages.items.size
        Text(
            when {
                count != pages.total ->
                    stringResource(R.string.convert_pages_some, format.count(count), format.count(pages.total))

                pages.isChanged -> pluralStringResource(R.plurals.convert_pages_arranged, count, format.count(count))

                else -> pluralStringResource(R.plurals.convert_pages_all, count, format.count(count))
            },
            style = MaterialTheme.typography.bodyMedium
        )
        QuietButton(stringResource(R.string.convert_arrange), onArrange)
    }

/** What has to be known or done about the files before anything else. */
@Composable
internal fun DocumentNotices(
    document: DocumentState,
    target: FileFormat,
    onUnlock: (PasswordQuestion, String) -> Unit
) {
    document.failed.forEach {
        Notice(stringResource(R.string.convert_left_out, isolated(it.name)), DesignR.drawable.ic_document)
    }
    val question = document.question(target)
    when {
        document.isOpening -> LoadingState(rows = 1)

        question != null -> PasswordPrompt(question, onUnlock)

        target == FileFormat.Pdf && document.files.any { (it.state as? FileState.Open)?.hadPassword == true } ->
            Notice(stringResource(R.string.convert_no_password), DesignR.drawable.ic_document)
    }
}

/**
 * Asks for a password. What is typed is never written anywhere, not even by Android when it has to close the app in
 * the background, so it is not kept with `rememberSaveable`.
 */
@Composable
private fun PasswordPrompt(question: PasswordQuestion, onUnlock: (PasswordQuestion, String) -> Unit) {
    val password = remember(question.file) { TextFieldState() }
    val wrong = stringResource(R.string.convert_password_wrong)
    val open = { if (password.text.isNotEmpty()) onUnlock(question, password.text.toString()) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
        Notice(
            stringResource(
                if (question.forRights) R.string.convert_restricted else R.string.convert_locked,
                isolated(question.name)
            ),
            DesignR.drawable.ic_document
        )
        OutlinedSecureTextField(
            state = password,
            // Without this, TalkBack only says that something is invalid.
            modifier = Modifier.fillMaxWidth().semantics { if (question.wrong) error(wrong) },
            label = { Text(stringResource(R.string.convert_password)) },
            supportingText = {
                Text(
                    if (question.wrong) wrong else stringResource(R.string.convert_password_kept),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            },
            isError = question.wrong,
            keyboardOptions = KeyboardOptions(
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done
            ),
            onKeyboardAction = { open() }
        )
        QuietButton(stringResource(R.string.convert_unlock), open)
    }
}

/** A name keeps its own direction inside a sentence. */
internal fun isolated(name: String) = "\u2068$name\u2069"

private val Paper.label: Int
    @StringRes get() = when (this) {
        Paper.A4 -> R.string.convert_paper_a4
        Paper.Letter -> R.string.convert_paper_letter
        Paper.Picture -> R.string.convert_paper_picture
    }

private val PageMargin.label: Int
    @StringRes get() = when (this) {
        PageMargin.None -> R.string.convert_margin_none
        PageMargin.Narrow -> R.string.convert_margin_narrow
        PageMargin.Wide -> R.string.convert_margin_wide
    }
