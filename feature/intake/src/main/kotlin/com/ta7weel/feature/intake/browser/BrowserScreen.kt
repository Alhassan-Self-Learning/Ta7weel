package com.ta7weel.feature.intake.browser

import android.content.ClipData
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.ta7weel.core.designsystem.R as DesignR
import com.ta7weel.core.designsystem.component.EmptyState
import com.ta7weel.core.designsystem.component.ErrorState
import com.ta7weel.core.designsystem.component.MoreMenu
import com.ta7weel.core.designsystem.component.Notice
import com.ta7weel.core.designsystem.component.RoundButton
import com.ta7weel.core.designsystem.component.RowAction
import com.ta7weel.core.designsystem.component.Ta7weelBottomSheet
import com.ta7weel.core.designsystem.format.rememberValueFormatter
import com.ta7weel.core.designsystem.theme.Sizes
import com.ta7weel.core.designsystem.theme.Spacing
import com.ta7weel.core.model.MediaKind
import com.ta7weel.feature.intake.Incoming
import com.ta7weel.feature.intake.R
import com.ta7weel.source.api.Link
import kotlinx.coroutines.launch

/**
 * A browser that notices videos. [onFound] gets what the user wants from the page, for the same sheet that opens for
 * a link. [onHint] shows a short text for a moment.
 */
@Composable
fun BrowserRoute(
    model: BrowserViewModel,
    onFound: (Incoming) -> Unit,
    onHint: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by model.state.collectAsStateWithLifecycle()
    val page by model.view.collectAsStateWithLifecycle()
    val forSheet by model.forSheet.collectAsStateWithLifecycle()
    val found by rememberUpdatedState(onFound)
    LaunchedEffect(forSheet) {
        forSheet?.let {
            model.sheetShown()
            found(it)
        }
    }
    val activity = LocalActivity.current
    DisposableEffect(model, activity) {
        activity?.let(model::attach)
        onDispose { activity?.let(model::detach) }
    }
    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(model, lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { model.watch() } }
    val hint = stringResource(R.string.browser_hint)
    val actions = remember(model, hint, onHint) {
        object : BrowserActions {
            override fun go(text: String) = model.go(text)
            override fun back() = model.back()
            override fun forward() = model.forward()
            override fun reload() = model.reload()
            override fun stop() = model.stop()
            override fun download() = model.download()
            override fun explain() = onHint(hint)
            override fun newTab() = model.newTab()
            override fun openInNewTab(address: String) = model.openInNewTab(address)
            override fun select(tab: Int) = model.select(tab)
            override fun closeTab(tab: Int) = model.closeTab(tab)
            override fun openWanted() = model.openWanted()
            override fun refuseWanted() = model.refuseWanted()
            override fun toggleBookmark() = model.toggleBookmark()
            override fun removeBookmark(address: String) = model.removeBookmark(address)
            override fun keepVisited(isOn: Boolean) = model.keepVisited(isOn)
            override fun clearVisited() = model.clearVisited()
            override fun blockAds(isOn: Boolean) = model.blockAds(isOn)
            override fun pictures() = model.pictures()
            override fun downloadLink(address: String) = model.downloadLink(address)
            override fun downloadPicture(address: String) = model.downloadPicture(address)
            override fun released() = model.released()
        }
    }
    BrowserScreen(state, actions, onClose, modifier) {
        page?.let { view ->
            key(view) {
                AndroidView(
                    factory = {
                        // It can still be in the place that it had before another tab was in front.
                        (view.parent as? ViewGroup)?.removeView(view)
                        view
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
    // After the others, so that back first ends the video.
    BackHandler(enabled = state.isFullScreen, onBack = model::leaveFullScreen)
}

internal interface BrowserActions {
    fun go(text: String)

    fun back()

    fun forward()

    fun reload()

    fun stop()

    fun download()

    /** Says what to do when no video was found. */
    fun explain()

    fun newTab()

    fun openInNewTab(address: String)

    fun select(tab: Int)

    fun closeTab(tab: Int)

    /** The answers to a page that wants a new window. */
    fun openWanted()

    fun refuseWanted()

    fun toggleBookmark()

    fun removeBookmark(address: String)

    fun keepVisited(isOn: Boolean)

    fun clearVisited()

    fun blockAds(isOn: Boolean)

    /** Looks for the pictures of the page. */
    fun pictures()

    fun downloadLink(address: String)

    fun downloadPicture(address: String)

    /** The sheet for what was pressed is closed. */
    fun released()
}

private enum class OpenSheet { Tabs, Places }

@Composable
internal fun BrowserScreen(
    state: BrowserState,
    actions: BrowserActions,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    page: @Composable () -> Unit
) {
    BackHandler(enabled = state.canGoBack, onBack = actions::back)
    var sheet by rememberSaveable { mutableStateOf<OpenSheet?>(null) }
    Column(modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))) {
        Row(
            Modifier.fillMaxWidth().padding(start = Spacing.xs, end = Spacing.l, top = Spacing.xs, bottom = Spacing.s),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RoundButton(DesignR.drawable.ic_close, stringResource(R.string.browser_close), onClose)
            AddressBar(state, actions, Modifier.weight(1f))
        }
        // Always there, so that the page does not jump.
        Box(Modifier.fillMaxWidth().height(4.dp)) {
            val label = stringResource(R.string.browser_progress)
            state.progress?.let {
                LinearProgressIndicator(
                    { it / 100f },
                    Modifier.fillMaxWidth().semantics { contentDescription = label }
                )
            }
        }
        Notes(state, actions)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                state.message == BrowserMessage.NoWebView -> Message {
                    ErrorState(
                        stringResource(R.string.browser_missing_title),
                        stringResource(R.string.browser_missing_body),
                        actionLabel = stringResource(R.string.browser_close),
                        onAction = onClose
                    )
                }

                state.message == BrowserMessage.Crashed -> Message {
                    ErrorState(
                        stringResource(R.string.browser_crashed_title),
                        stringResource(R.string.browser_crashed_body),
                        actionLabel = stringResource(R.string.browser_close),
                        onAction = onClose
                    )
                }

                state.address == null && state.progress == null -> Message {
                    EmptyState(
                        stringResource(R.string.browser_start_title),
                        stringResource(R.string.browser_start_body)
                    )
                }

                else -> page()
            }
        }
        if (state.message != BrowserMessage.NoWebView) Tools(state, actions) { sheet = it }
    }
    Sheets(state, actions, sheet) { sheet = null }
}

@Composable
private fun Notes(state: BrowserState, actions: BrowserActions) {
    val text = when (state.message) {
        BrowserMessage.Refused -> R.string.browser_refused
        BrowserMessage.TooManyTabs -> R.string.browser_too_many_tabs
        BrowserMessage.NoPictures -> R.string.browser_no_pictures
        BrowserMessage.NoWebView, BrowserMessage.Crashed, null -> null
    }
    val place = Modifier.padding(horizontal = Spacing.l, vertical = Spacing.s)
    if (text != null) Notice(stringResource(text), DesignR.drawable.ic_info, place)
    if (state.wanted != null) {
        Notice(
            stringResource(R.string.browser_wanted, hostOf(state.wanted)),
            DesignR.drawable.ic_info,
            place.semantics { liveRegion = LiveRegionMode.Polite },
            listOf(
                RowAction(stringResource(R.string.browser_wanted_open), onClick = actions::openWanted),
                RowAction(stringResource(R.string.browser_wanted_stay), onClick = actions::refuseWanted)
            )
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Sheets(state: BrowserState, actions: BrowserActions, open: OpenSheet?, onClose: () -> Unit) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    fun andClose(action: () -> Unit) {
        onClose()
        action()
    }
    when (open) {
        OpenSheet.Tabs -> Ta7weelBottomSheet(onClose) {
            TabsSheet(
                state.tabs,
                onSelect = { andClose { actions.select(it) } },
                onClose = actions::closeTab,
                onNew = { andClose(actions::newTab) }
            )
        }

        OpenSheet.Places -> Ta7weelBottomSheet(onClose) {
            PlacesSheet(
                state.places ?: PlacesState(),
                onOpen = { andClose { actions.go(it) } },
                onRemove = actions::removeBookmark,
                onKeepVisited = actions::keepVisited,
                onClear = actions::clearVisited
            )
        }

        null -> Unit
    }
    if (state.pressed != null) {
        Ta7weelBottomSheet(actions::released) {
            PressedSheet(
                state.pressed,
                actions,
                onCopy = { address ->
                    actions.released()
                    scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(null, address))) }
                }
            )
        }
    }
}

@Composable
private fun Message(content: @Composable () -> Unit) =
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Alignment.TopCenter) { content() }

/** Shows the site, and the whole address while someone writes in it. */
@Composable
private fun AddressBar(state: BrowserState, actions: BrowserActions, modifier: Modifier) {
    val address = state.address
    var typed by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    var isEditing by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val link = address?.let(Link::parse)
    LaunchedEffect(address, isEditing) {
        // In a new tab, nothing of the page before is left.
        if (!isEditing) typed = TextFieldValue(address?.let(::hostOf).orEmpty())
    }
    val go: () -> Unit = {
        if (typed.text.isNotBlank()) {
            actions.go(typed.text)
            focus.clearFocus()
        }
    }
    OutlinedTextField(
        value = typed,
        onValueChange = { typed = it },
        modifier = modifier.onFocusChanged {
            if (it.isFocused && !isEditing && address != null) {
                // Everything is marked, so the next letter begins a new search.
                typed = TextFieldValue(address, TextRange(0, address.length))
            }
            isEditing = it.isFocused
        },
        label = { Text(stringResource(R.string.browser_field)) },
        leadingIcon = { Icon(painterResource(DesignR.drawable.ic_search), contentDescription = null) },
        trailingIcon = if (address == null || isEditing) {
            null
        } else if (state.progress == null) {
            { Tool(DesignR.drawable.ic_reload, R.string.browser_reload, actions::reload) }
        } else {
            { Tool(DesignR.drawable.ic_close, R.string.browser_stop, actions::stop) }
        },
        supportingText = if (link != null && !link.isSecure && !isEditing) {
            { Text(stringResource(R.string.browser_insecure)) }
        } else {
            null
        },
        singleLine = true,
        shape = MaterialTheme.shapes.medium,
        textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Uri,
            imeAction = ImeAction.Go,
            autoCorrectEnabled = false
        ),
        keyboardActions = KeyboardActions(onGo = { go() })
    )
}

@Composable
private fun Tools(state: BrowserState, actions: BrowserActions, onSheet: (OpenSheet) -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = Spacing.s, vertical = Spacing.s),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Tool(DesignR.drawable.ic_back, R.string.browser_back, actions::back, state.canGoBack)
            TabsButton(state.tabs.size) { onSheet(OpenSheet.Tabs) }
            PageMenu(state, actions) { onSheet(OpenSheet.Places) }
            if (state.address != null) {
                Box(Modifier.weight(1f), Alignment.CenterEnd) { DownloadButton(state.finds, actions) }
            }
        }
    }
}

/** How many pages are open, in a small frame, as browsers on phones show it. */
@Composable
private fun TabsButton(count: Int, onClick: () -> Unit) {
    val number = rememberValueFormatter().count(count)
    val label = pluralStringResource(R.plurals.browser_tabs_open, count, number)
    IconButton(onClick, Modifier.size(Sizes.touch).semantics { contentDescription = label }) {
        Box(
            Modifier
                .sizeIn(minWidth = 24.dp, minHeight = 24.dp)
                .border(2.dp, LocalContentColor.current, MaterialTheme.shapes.extraSmall)
                .padding(horizontal = Spacing.xs)
                .clearAndSetSemantics { },
            Alignment.Center
        ) {
            Text(number, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun PageMenu(state: BrowserState, actions: BrowserActions, onPlaces: () -> Unit) =
    MoreMenu(stringResource(R.string.browser_more)) {
        val isPage = state.address != null
        Item(stringResource(R.string.browser_new_tab), actions::newTab, enabled = isPage)
        Item(stringResource(R.string.browser_forward), actions::forward, enabled = state.canGoForward)
        Item(stringResource(R.string.browser_bookmarks), onPlaces)
        Item(
            stringResource(if (state.isBookmarked) R.string.browser_bookmark_remove else R.string.browser_bookmark_add),
            actions::toggleBookmark,
            enabled = isPage
        )
        Item(stringResource(R.string.browser_pictures), actions::pictures, enabled = isPage)
        Toggle(stringResource(R.string.browser_block_ads), state.blocksAds, actions::blockAds)
    }

@Composable
private fun Tool(icon: Int, label: Int, onClick: () -> Unit, enabled: Boolean = true) {
    IconButton(onClick, Modifier.size(Sizes.touch), enabled) {
        Icon(painterResource(icon), contentDescription = stringResource(label))
    }
}

/** TalkBack says it when a video turns up. */
@Composable
private fun DownloadButton(finds: List<PageFind>, actions: BrowserActions) {
    val modifier = Modifier.heightIn(min = Sizes.touch).semantics { liveRegion = LiveRegionMode.Polite }
    if (finds.isNotEmpty()) {
        val isSound = finds.all { it is PageFind.Media && it.kind == MediaKind.Audio }
        Button(actions::download, modifier) {
            Icon(
                painterResource(DesignR.drawable.ic_download),
                contentDescription = null,
                Modifier.padding(end = Spacing.s).size(20.dp)
            )
            Text(
                stringResource(if (isSound) R.string.browser_download_sound else R.string.browser_download),
                style = MaterialTheme.typography.labelLarge
            )
        }
    } else {
        FilledTonalButton(actions::explain, modifier) {
            Text(stringResource(R.string.browser_nothing), style = MaterialTheme.typography.labelLarge)
        }
    }
}
