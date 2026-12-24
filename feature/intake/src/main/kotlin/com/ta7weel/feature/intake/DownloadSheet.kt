package com.ta7weel.feature.intake

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ta7weel.core.designsystem.R as DesignR
import com.ta7weel.core.designsystem.component.MainButton
import com.ta7weel.core.designsystem.component.Notice
import com.ta7weel.core.designsystem.component.OptionChip
import com.ta7weel.core.designsystem.component.SectionTitle
import com.ta7weel.core.designsystem.component.SheetLayout
import com.ta7weel.core.designsystem.component.SwitchRow
import com.ta7weel.core.designsystem.theme.Spacing
import com.ta7weel.core.files.SafeName
import com.ta7weel.core.model.FileFormat
import com.ta7weel.source.api.Link
import com.ta7weel.source.api.LinkNames
import com.ta7weel.source.api.Platform

/**
 * The questions before a download. When [platform] can be asked, it shows what is in the post first.
 * [onStarted] gets the name of the download, and is called when the screen may close.
 */
@Composable
fun DownloadRoute(
    link: Link,
    platform: Platform?,
    onStarted: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (platform == null) {
        FileRoute(link, onStarted, modifier)
    } else {
        PostRoute(link, platform, onStarted, onClose, modifier) { FileRoute(link, onStarted, modifier) }
    }
}

@Composable
private fun FileRoute(link: Link, onStarted: (String) -> Unit, modifier: Modifier) {
    val model: DownloadViewModel = hiltViewModel()
    val title by model.started.collectAsStateWithLifecycle()
    ReactTo(title, model::seen, onStarted)
    val name = SafeName.clean(LinkNames.of(link))
    val targets by produceState(emptyList(), name) { value = model.targetsFor(name) }
    DownloadSheet(
        name = name,
        link = link,
        showsRights = model.showsRights,
        onStart = { isPrivate, target -> model.start(link, name, isPrivate, target) },
        modifier = modifier,
        targets = targets
    )
}

/** Passes [title] on once, when the job system has the download. */
@Composable
internal fun ReactTo(title: String?, onSeen: () -> Unit, onStarted: (String) -> Unit) {
    val seen by rememberUpdatedState(onSeen)
    val started by rememberUpdatedState(onStarted)
    LaunchedEffect(title) {
        title?.let {
            seen()
            started(it)
        }
    }
}

/** [onStart] gets whether the download is private, and what the file becomes, which is null when it stays as it is. */
@Composable
internal fun DownloadSheet(
    name: String,
    link: Link,
    showsRights: Boolean,
    onStart: (Boolean, FileFormat?) -> Unit,
    modifier: Modifier = Modifier,
    /** What this phone can turn the file into. Empty when the link does not say what it leads to. */
    targets: List<FileFormat> = emptyList()
) {
    var target by rememberSaveable(link.address) { mutableStateOf<FileFormat?>(null) }
    var isPrivate by rememberSaveable(link.address) { mutableStateOf(false) }
    val button = if (link.isSecure) R.string.intake_download_start else R.string.intake_download_start_anyway
    SheetLayout(
        // The name and the site keep their own direction.
        title = "\u2068$name\u2069",
        supporting = stringResource(R.string.intake_download_from, "\u2068${link.host}\u2069"),
        modifier = modifier,
        action = { MainButton(stringResource(button), { onStart(isPrivate, target) }, Modifier.fillMaxWidth()) }
    ) {
        if (!link.isSecure) Notice(stringResource(R.string.intake_download_http), DesignR.drawable.ic_info)
        if (showsRights) Notice(stringResource(R.string.intake_download_rights), DesignR.drawable.ic_info)
        if (targets.isNotEmpty()) {
            ThenConvert(targets, target) { target = it }
            if (target != FileFormat.Pdf && FileFormat.fromName(name) in FileFormat.office &&
                targets.any { it in asText }
            ) {
                Notice(stringResource(R.string.intake_download_text_only), DesignR.drawable.ic_document)
            }
        }
        PrivateSwitch(isPrivate, { isPrivate = it })
    }
}

private val asText = setOf(FileFormat.Txt, FileFormat.Html, FileFormat.Csv)

@Composable
private fun ThenConvert(targets: List<FileFormat>, chosen: FileFormat?, onChoose: (FileFormat?) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        SectionTitle(stringResource(R.string.intake_download_convert))
        FlowRow(
            modifier = Modifier.selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
            verticalArrangement = Arrangement.spacedBy(Spacing.s)
        ) {
            OptionChip(stringResource(R.string.intake_download_keep), chosen == null, { onChoose(null) })
            targets.forEach { OptionChip(it.label, it == chosen, { onChoose(it) }) }
        }
    }
}

@Composable
internal fun PrivateSwitch(isPrivate: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) = SwitchRow(
    stringResource(R.string.intake_download_private),
    stringResource(R.string.intake_download_private_body),
    isPrivate,
    onChange,
    modifier
)
