package com.ta7weel.feature.intake.browser

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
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
import com.ta7weel.core.designsystem.component.Notice
import com.ta7weel.core.designsystem.component.RoundButton
import com.ta7weel.core.designsystem.theme.Sizes
import com.ta7weel.core.designsystem.theme.Spacing
import com.ta7weel.feature.intake.Incoming
import com.ta7weel.feature.intake.R
import com.ta7weel.source.api.Link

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
        }
    }
    BrowserScreen(state, actions, onClose, modifier) {
        page?.let { view -> AndroidView(factory = { view }, modifier = Modifier.fillMaxSize()) }
    }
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
}

@Composable
internal fun BrowserScreen(
    state: BrowserState,
    actions: BrowserActions,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    page: @Composable () -> Unit
) {
    BackHandler(enabled = state.canGoBack, onBack = actions::back)
    Column(modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))) {
        Row(
            Modifier.fillMaxWidth().padding(start = Spacing.xs, end = Spacing.l, top = Spacing.xs, bottom = Spacing.s),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RoundButton(DesignR.drawable.ic_close, stringResource(R.string.browser_close), onClose)
            AddressBar(state.address, actions::go, Modifier.weight(1f))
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
        if (state.message == BrowserMessage.Refused) {
            Notice(
                stringResource(R.string.browser_refused),
                DesignR.drawable.ic_info,
                Modifier.padding(horizontal = Spacing.l, vertical = Spacing.s)
            )
        }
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
        if (state.address != null) Tools(state, actions)
    }
}

@Composable
private fun Message(content: @Composable () -> Unit) =
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Alignment.TopCenter) { content() }

/** Shows the site, and the whole address while someone writes in it. */
@Composable
private fun AddressBar(address: String?, onGo: (String) -> Unit, modifier: Modifier) {
    var typed by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    var isEditing by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val link = address?.let(Link::parse)
    LaunchedEffect(address, isEditing) {
        if (!isEditing && address != null) typed = TextFieldValue(link?.host?.removePrefix("www.") ?: address)
    }
    val go: () -> Unit = {
        if (typed.text.isNotBlank()) {
            onGo(typed.text)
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
private fun Tools(state: BrowserState, actions: BrowserActions) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = Spacing.s, vertical = Spacing.s),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Tool(DesignR.drawable.ic_back, R.string.browser_back, actions::back, state.canGoBack)
            Tool(DesignR.drawable.ic_forward, R.string.browser_forward, actions::forward, state.canGoForward)
            if (state.progress == null) {
                Tool(DesignR.drawable.ic_reload, R.string.browser_reload, actions::reload)
            } else {
                Tool(DesignR.drawable.ic_close, R.string.browser_stop, actions::stop)
            }
            Box(Modifier.weight(1f), Alignment.CenterEnd) { DownloadButton(state.finds.isNotEmpty(), actions) }
        }
    }
}

@Composable
private fun Tool(icon: Int, label: Int, onClick: () -> Unit, enabled: Boolean = true) {
    IconButton(onClick, Modifier.size(Sizes.touch), enabled) {
        Icon(painterResource(icon), contentDescription = stringResource(label))
    }
}

/** TalkBack says it when a video turns up. */
@Composable
private fun DownloadButton(hasFound: Boolean, actions: BrowserActions) {
    val modifier = Modifier.heightIn(min = Sizes.touch).semantics { liveRegion = LiveRegionMode.Polite }
    if (hasFound) {
        Button(actions::download, modifier) {
            Icon(
                painterResource(DesignR.drawable.ic_download),
                contentDescription = null,
                Modifier.padding(end = Spacing.s).size(20.dp)
            )
            Text(stringResource(R.string.browser_download), style = MaterialTheme.typography.labelLarge)
        }
    } else {
        FilledTonalButton(actions::explain, modifier) {
            Text(stringResource(R.string.browser_nothing), style = MaterialTheme.typography.labelLarge)
        }
    }
}
