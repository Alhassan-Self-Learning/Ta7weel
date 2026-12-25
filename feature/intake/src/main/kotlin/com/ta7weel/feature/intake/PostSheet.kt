package com.ta7weel.feature.intake

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ta7weel.core.designsystem.R as DesignR
import com.ta7weel.core.designsystem.component.EmptyState
import com.ta7weel.core.designsystem.component.ErrorState
import com.ta7weel.core.designsystem.component.Fact
import com.ta7weel.core.designsystem.component.FactList
import com.ta7weel.core.designsystem.component.FileKind
import com.ta7weel.core.designsystem.component.ListSheetLayout
import com.ta7weel.core.designsystem.component.MainButton
import com.ta7weel.core.designsystem.component.Notice
import com.ta7weel.core.designsystem.component.PickRow
import com.ta7weel.core.designsystem.component.QuietButton
import com.ta7weel.core.designsystem.format.rememberValueFormatter
import com.ta7weel.core.designsystem.theme.Spacing
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.MediaKind
import com.ta7weel.source.api.Link
import com.ta7weel.source.api.LinkNames
import com.ta7weel.source.api.Platform
import com.ta7weel.source.api.PostProblem
import com.ta7weel.source.api.RemoteItem
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/** Asks [platform] about [link]. [otherwise] is shown when it turns out to be no post. */
@Composable
internal fun PostRoute(
    link: Link,
    platform: Platform,
    onStarted: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    otherwise: @Composable () -> Unit
) {
    val model: PostViewModel = hiltViewModel()
    LaunchedEffect(link) { model.open(link) }
    val state by model.state.collectAsStateWithLifecycle()
    val title by model.started.collectAsStateWithLifecycle()
    ReactTo(title, model::seen, onStarted)
    var showsGuide by rememberSaveable(link.address) { mutableStateOf(false) }
    when {
        // A short link of a platform with an app of its own, which leads to a list or a person.
        state == PostState.NotHere && platform.guide != null ->
            HandOffSheet(platform, link, onClose, modifier, HandOffReason.NotAPost)

        state == PostState.NotHere -> otherwise()

        showsGuide -> HandOffSheet(platform, link, onClose, modifier, HandOffReason.PostRefused)

        else -> {
            val guide = { showsGuide = true }
            PostSheet(
                state,
                platform.name(language()),
                model,
                onClose,
                modifier,
                guide.takeIf {
                    platform.guide != null
                }
            )
        }
    }
}

/** What the user can do with a post. */
internal interface PostActions {
    val showsRights: Boolean

    fun pick(index: Int, isPicked: Boolean)

    fun pickAll()

    fun pickNone()

    fun start(isPrivate: Boolean)

    fun tryAgain()

    fun acceptHttp()

    suspend fun preview(link: Link): ImageBitmap?
}

@Composable
internal fun PostSheet(
    state: PostState,
    platform: String,
    actions: PostActions,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    /** Shows how the official app saves it. Null where there is no guide. */
    onOwnApp: (() -> Unit)? = null
) = Box(modifier) {
    val close = stringResource(R.string.intake_close)
    when (state) {
        is PostState.Found -> Choices(state, platform, actions)

        PostState.Looking, PostState.NotHere -> Waiting(stringResource(R.string.intake_post_looking, platform))

        is PostState.Refused -> Scrolling {
            val way = onOwnApp?.takeIf { state.problem in helpedByOwnApp }
            val action = if (way == null) close else stringResource(R.string.intake_post_own_app, platform)
            EmptyState(
                refusalTitle(state.problem, platform),
                refusalBody(state, platform),
                actionLabel = action,
                onAction = way ?: onClose
            )
        }

        PostState.AsksForHttp -> Scrolling {
            ErrorState(
                stringResource(R.string.intake_post_http_title),
                stringResource(R.string.intake_download_http),
                actionLabel = stringResource(R.string.intake_post_http_continue),
                onAction = actions::acceptHttp
            )
        }

        is PostState.NoAnswer -> Scrolling {
            if (state.reason in elsewhere) {
                ErrorState(
                    stringResource(R.string.intake_post_elsewhere_title),
                    stringResource(R.string.intake_post_elsewhere_body),
                    actionLabel = close,
                    onAction = onClose
                )
            } else {
                ErrorState(
                    stringResource(R.string.intake_post_no_answer_title, platform),
                    stringResource(R.string.intake_post_no_answer_body),
                    actionLabel = stringResource(R.string.intake_post_try_again),
                    onAction = actions::tryAgain
                )
            }
        }
    }
}

/** What someone who is signed in to the official app can often still save there. */
private val helpedByOwnApp =
    setOf(PostProblem.Private, PostProblem.NoMedia, PostProblem.Busy, PostProblem.NotUnderstood, PostProblem.OtherPhone)

/** The address goes on to a place where Ta7weel never goes. */
private val elsewhere = setOf(ErrorCode.RestrictedPlatform, ErrorCode.PrivateAddress)

@Composable
private fun Scrolling(content: @Composable () -> Unit) =
    Box(Modifier.verticalScroll(rememberScrollState())) { content() }

@Composable
private fun Choices(found: PostState.Found, platform: String, actions: PostActions) {
    val key = found.items.first().link.address
    var isPrivate by rememberSaveable(key) { mutableStateOf(false) }
    val chosen = found.chosen
    val isInsecure = chosen.any { !it.link.isSecure }
    val format = rememberValueFormatter()
    val button = when {
        isInsecure -> stringResource(R.string.intake_download_start_anyway)
        chosen.size < 2 -> stringResource(R.string.intake_download_start)
        else -> pluralStringResource(R.plurals.intake_post_start, chosen.size, format.count(chosen.size))
    }
    ListSheetLayout(
        title = "\u2068${found.post?.title ?: found.post?.author ?: platform}\u2069",
        supporting = stringResource(R.string.intake_download_from, platform),
        action = {
            MainButton(button, { actions.start(isPrivate) }, Modifier.fillMaxWidth(), enabled = chosen.isNotEmpty())
        }
    ) {
        item { About(found, Modifier.padding(top = Spacing.s)) }
        if (isInsecure) item { Notice(stringResource(R.string.intake_post_http), DesignR.drawable.ic_info) }
        if (actions.showsRights) {
            item { Notice(stringResource(R.string.intake_download_rights), DesignR.drawable.ic_info) }
        }
        item { Count(found, actions) }
        itemsIndexed(found.items) { index, item ->
            val preview by produceState<ImageBitmap?>(null, item) { value = item.preview?.let { actions.preview(it) } }
            val kind = item.format?.kind ?: MediaKind.Video
            val isSound = found.onlyOne && kind == MediaKind.Audio
            PickRow(
                title = if (isSound) stringResource(R.string.intake_post_sound) else titleOf(item),
                detail = listOfNotNull(item.format?.label, item.size?.let(format::fileSize))
                    // Each part keeps its own direction, or the number would leave its unit.
                    .joinToString(" · ") { "\u2068$it\u2069" },
                kind = kind.toFileKind(),
                picked = index in found.picked,
                onPick = { actions.pick(index, it) },
                onlyOne = found.onlyOne,
                preview = preview
            )
        }
        if (found.post?.hasMore == true) {
            item {
                val count = found.items.size
                Notice(
                    pluralStringResource(R.plurals.intake_post_more, count, format.count(count)),
                    DesignR.drawable.ic_info
                )
            }
        }
        item { PrivateSwitch(isPrivate, { isPrivate = it }, Modifier.padding(top = Spacing.s)) }
    }
}

@Composable
private fun About(found: PostState.Found, modifier: Modifier) {
    val author = found.post?.author ?: stringResource(R.string.intake_post_unknown)
    val licence = found.post?.licence ?: stringResource(R.string.intake_post_no_licence)
    FactList(
        listOf(
            Fact(stringResource(R.string.intake_post_author), "\u2068$author\u2069"),
            Fact(stringResource(R.string.intake_post_licence), "\u2068$licence\u2069")
        ),
        modifier
    )
}

/** What is picked so far, and a way to change all of it at once. */
@Composable
private fun Count(found: PostState.Found, actions: PostActions) {
    val total = found.items.size
    val format = rememberValueFormatter()
    if (found.onlyOne || total == 1) {
        val text = if (total == 1) R.string.intake_post_one else R.string.intake_post_versions
        Text(stringResource(text), Modifier.padding(top = Spacing.s), style = MaterialTheme.typography.titleMedium)
        return
    }
    val isAll = found.picked.size == total
    Column(Modifier.padding(top = Spacing.s)) {
        Text(
            pluralStringResource(
                R.plurals.intake_post_count,
                total,
                format.count(found.picked.size),
                format.count(total)
            ),
            style = MaterialTheme.typography.titleMedium
        )
        QuietButton(
            stringResource(if (isAll) R.string.intake_post_none else R.string.intake_post_all),
            onClick = if (isAll) actions::pickNone else actions::pickAll,
            modifier = Modifier.padding(vertical = Spacing.xs)
        )
    }
}

private fun titleOf(item: RemoteItem): String {
    val name = item.name ?: LinkNames.of(item.link)
    return item.label ?: item.savedAs?.let { "${name.substringBeforeLast('.')}.${it.extension}" } ?: name
}

private val RemoteItem.format: FileFormat?
    get() = savedAs ?: name?.let(FileFormat::fromName) ?: FileFormat.fromMimeType(mimeType)

private fun MediaKind.toFileKind() = when (this) {
    MediaKind.Image -> FileKind.Image
    MediaKind.Video -> FileKind.Video
    MediaKind.Audio -> FileKind.Audio
    MediaKind.Document -> FileKind.Document
}

@Composable
private fun refusalTitle(problem: PostProblem, platform: String): String = when (problem) {
    PostProblem.Gone -> stringResource(R.string.intake_post_gone_title)
    PostProblem.Private -> stringResource(R.string.intake_post_private_title)
    PostProblem.DownloadsOff -> stringResource(R.string.intake_post_off_title)
    PostProblem.NoMedia -> stringResource(R.string.intake_post_empty_title)
    PostProblem.Busy -> stringResource(R.string.intake_post_busy_title, platform)
    PostProblem.Live -> stringResource(R.string.intake_post_live_title)
    PostProblem.NeedsPage -> stringResource(R.string.intake_post_page_title)
    PostProblem.Protected -> stringResource(R.string.intake_post_protected_title)
    PostProblem.OtherCountry -> stringResource(R.string.intake_post_country_title)
    PostProblem.NotUnderstood -> stringResource(R.string.intake_post_changed_title, platform)
    PostProblem.OtherPhone -> stringResource(R.string.intake_post_phone_title)
}

@Composable
private fun refusalBody(refused: PostState.Refused, platform: String): String = when (refused.problem) {
    PostProblem.Gone -> stringResource(R.string.intake_post_gone_body)
    PostProblem.Private -> stringResource(R.string.intake_post_private_body, platform)
    PostProblem.DownloadsOff -> stringResource(R.string.intake_post_off_body)
    PostProblem.NoMedia -> stringResource(R.string.intake_post_empty_body)
    PostProblem.Busy -> refused.wait?.let { waitText(it) } ?: stringResource(R.string.intake_post_busy_body)
    PostProblem.Live -> stringResource(R.string.intake_post_live_body)
    PostProblem.NeedsPage -> stringResource(R.string.intake_post_page_body)
    PostProblem.Protected -> stringResource(R.string.intake_post_protected_body)
    PostProblem.OtherCountry -> stringResource(R.string.intake_post_country_body, platform)
    PostProblem.NotUnderstood -> stringResource(R.string.intake_post_changed_body)
    PostProblem.OtherPhone -> stringResource(R.string.intake_post_phone_body, platform)
}

/** Rounded up, so that the next try is never too early. */
@Composable
private fun waitText(wait: Duration): String {
    val minutes = ((wait.inWholeSeconds + 59) / 60).toInt().coerceAtLeast(1)
    val isLong = wait > LONGEST_IN_MINUTES
    val count = if (isLong) (minutes + 59) / 60 else minutes
    val text = if (isLong) R.plurals.intake_post_busy_hours else R.plurals.intake_post_busy_minutes
    return pluralStringResource(text, count, rememberValueFormatter().count(count))
}

private val LONGEST_IN_MINUTES = 90.minutes
