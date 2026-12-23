package com.ta7weel.feature.intake

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import com.ta7weel.core.designsystem.component.SheetLayout
import com.ta7weel.core.designsystem.component.SwitchRow
import com.ta7weel.core.files.SafeName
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
    DownloadSheet(name, link, model.showsRights, onStart = { model.start(link, name, it) }, modifier)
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

/** [onStart] gets whether the download is private. */
@Composable
internal fun DownloadSheet(
    name: String,
    link: Link,
    showsRights: Boolean,
    onStart: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var isPrivate by rememberSaveable(link.address) { mutableStateOf(false) }
    val button = if (link.isSecure) R.string.intake_download_start else R.string.intake_download_start_anyway
    SheetLayout(
        // The name and the site keep their own direction.
        title = "\u2068$name\u2069",
        supporting = stringResource(R.string.intake_download_from, "\u2068${link.host}\u2069"),
        modifier = modifier,
        action = { MainButton(stringResource(button), { onStart(isPrivate) }, Modifier.fillMaxWidth()) }
    ) {
        if (!link.isSecure) Notice(stringResource(R.string.intake_download_http), DesignR.drawable.ic_info)
        if (showsRights) Notice(stringResource(R.string.intake_download_rights), DesignR.drawable.ic_info)
        PrivateSwitch(isPrivate, { isPrivate = it })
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
