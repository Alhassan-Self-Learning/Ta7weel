package com.ta7weel.feature.intake.browser

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ta7weel.core.designsystem.R as DesignR
import com.ta7weel.core.designsystem.component.FileKind
import com.ta7weel.core.designsystem.component.ListSheetLayout
import com.ta7weel.core.designsystem.component.MainButton
import com.ta7weel.core.designsystem.component.Notice
import com.ta7weel.core.designsystem.component.PickRow
import com.ta7weel.core.designsystem.component.QuietButton
import com.ta7weel.core.designsystem.format.rememberValueFormatter
import com.ta7weel.core.designsystem.theme.Spacing
import com.ta7weel.core.model.FileFormat
import com.ta7weel.feature.intake.IntakeState
import com.ta7weel.feature.intake.PrivateSwitch
import com.ta7weel.feature.intake.R
import com.ta7weel.feature.intake.ReactTo
import com.ta7weel.feature.intake.Waiting
import com.ta7weel.feature.intake.language
import com.ta7weel.source.api.Link
import com.ta7weel.source.api.LinkNames

/**
 * The videos of a page, to choose from. [onPost] opens the sheet of a platform for a post that is part of the page.
 * [onStarted] gets the name of the download.
 */
@Composable
fun PageRoute(
    page: IntakeState.Page,
    onPost: (Link) -> Unit,
    onStarted: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val model: PageViewModel = hiltViewModel()
    LaunchedEffect(page) { model.open(page) }
    val offer by model.offer.collectAsStateWithLifecycle()
    val title by model.started.collectAsStateWithLifecycle()
    ReactTo(title, model::seen, onStarted)
    val found = offer
    if (found == null) {
        Waiting(stringResource(R.string.browser_sheet_looking))
    } else {
        PageSheet(
            page.title,
            found.finds,
            model.showsRights,
            onStart = { videos, isPrivate -> model.start(page.title, videos, isPrivate) },
            onPost = onPost,
            modifier = modifier,
            isIncomplete = found.isIncomplete
        )
    }
}

@Composable
internal fun PageSheet(
    title: String?,
    finds: List<PageFind>,
    showsRights: Boolean,
    onStart: (List<PageFind.Video>, Boolean) -> Unit,
    onPost: (Link) -> Unit,
    modifier: Modifier = Modifier,
    isIncomplete: Boolean = false
) {
    if (finds.isEmpty()) {
        NothingToDownload(modifier)
        return
    }
    val videos = finds.filterIsInstance<PageFind.Video>()
    val posts = finds.filterIsInstance<PageFind.Post>()
    val key = finds.firstOrNull()?.link?.address
    var picked by rememberSaveable(key) { mutableStateOf(if (videos.isEmpty()) emptyList() else listOf(0)) }
    var isPrivate by rememberSaveable(key) { mutableStateOf(false) }
    val chosen = videos.filterIndexed { index, _ -> index in picked }
    val isInsecure = chosen.any { !it.link.isSecure }
    val format = rememberValueFormatter()
    val button = when {
        isInsecure -> stringResource(R.string.intake_download_start_anyway)
        chosen.size < 2 -> stringResource(R.string.intake_download_start)
        else -> pluralStringResource(R.plurals.intake_post_start, chosen.size, format.count(chosen.size))
    }
    val name = title?.takeIf(String::isNotBlank) ?: stringResource(R.string.browser_sheet_title)
    ListSheetLayout(
        // Written by the site, in any language.
        title = "\u2068$name\u2069",
        supporting = stringResource(R.string.browser_sheet_body),
        modifier = modifier,
        action = {
            if (videos.isNotEmpty()) {
                MainButton(
                    button,
                    { onStart(chosen, isPrivate) },
                    Modifier.fillMaxWidth(),
                    enabled = chosen.isNotEmpty()
                )
            }
        }
    ) {
        if (isIncomplete) item { Notice(stringResource(R.string.browser_sheet_incomplete), DesignR.drawable.ic_info) }
        if (isInsecure) item { Notice(stringResource(R.string.intake_post_http), DesignR.drawable.ic_info) }
        if (showsRights) item { Notice(stringResource(R.string.intake_download_rights), DesignR.drawable.ic_info) }
        itemsIndexed(videos) { index, video ->
            PickRow(
                title = LinkNames.of(video.link),
                detail = detailOf(video),
                kind = FileKind.Video,
                picked = index in picked,
                onPick = { picked = if (it) picked + index else picked - index }
            )
        }
        items(posts) { post ->
            QuietButton(
                stringResource(R.string.browser_sheet_post, post.platform.name(language())),
                { onPost(post.link) },
                Modifier.fillMaxWidth(),
                DesignR.drawable.ic_open
            )
        }
        if (videos.isNotEmpty()) {
            item { PrivateSwitch(isPrivate, { isPrivate = it }, Modifier.padding(top = Spacing.s)) }
        }
    }
}

@Composable
private fun NothingToDownload(modifier: Modifier) = ListSheetLayout(
    title = stringResource(R.string.browser_sheet_none_title),
    supporting = stringResource(R.string.browser_sheet_none_body),
    modifier = modifier,
    action = {}
) {}

/** Each part keeps its own direction, or a number would leave its unit. */
@Composable
private fun detailOf(video: PageFind.Video): String {
    val format = rememberValueFormatter()
    val size = if (video.width != null && video.height != null) {
        stringResource(R.string.browser_sheet_size, format.count(video.width), format.count(video.height))
    } else {
        null
    }
    val kind = if (video.isStream) {
        stringResource(R.string.browser_sheet_stream)
    } else {
        FileFormat.fromName(LinkNames.of(video.link))?.label
    }
    return listOfNotNull(kind, size, video.link.host).joinToString(" · ") { "\u2068$it\u2069" }
}
