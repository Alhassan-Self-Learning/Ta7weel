package com.ta7weel.core.designsystem.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheet
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.dp
import com.ta7weel.core.designsystem.R
import com.ta7weel.core.designsystem.theme.Sizes
import com.ta7weel.core.designsystem.theme.Spacing
import kotlinx.coroutines.launch

/** Open or closed, with no half-open stop in between. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberSheetState(): SheetState =
    rememberBottomSheetState(SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))

/** Slides up over the current screen. Put a [SheetLayout] in it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Ta7weelBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    state: SheetState = rememberSheetState(),
    content: @Composable ColumnScope.() -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = state,
        containerColor = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
        dragHandle = { DragHandle() },
        content = content
    )
}

/**
 * The same sheet for an activity that is nothing but a sheet, over another app.
 *
 * [Ta7weelBottomSheet] opens a second window. Here the see-through window of the activity is enough, and the sheet
 * is there sooner.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Ta7weelSheetWindow(
    onDismissRequest: () -> Unit,
    state: SheetState = rememberSheetState(),
    content: @Composable ColumnScope.() -> Unit
) {
    val scope = rememberCoroutineScope()
    val close: () -> Unit = {
        scope.launch {
            state.hide()
            onDismissRequest()
        }
    }
    val shade by animateFloatAsState(if (state.targetValue == SheetValue.Hidden) 0f else 1f, label = "Shade")
    val shadeColor = BottomSheetDefaults.ScrimColor
    val closeLabel = stringResource(R.string.ds_sheet_handle)
    Box(Modifier.fillMaxSize().semantics { isTraversalGroup = true }) {
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind { drawRect(shadeColor, alpha = shade * shadeColor.alpha) }
                .pointerInput(state) { detectTapGestures { close() } }
                .semantics {
                    // TalkBack comes to the sheet first, and to the space around it last.
                    traversalIndex = 1f
                    contentDescription = closeLabel
                    onClick {
                        close()
                        true
                    }
                }
        )
        Box(Modifier.fillMaxSize().statusBarsPadding()) {
            BottomSheet(
                modifier = Modifier.align(Alignment.TopCenter),
                state = state,
                onDismissRequest = onDismissRequest,
                containerColor = MaterialTheme.colorScheme.background,
                contentColor = MaterialTheme.colorScheme.onBackground,
                tonalElevation = 0.dp,
                dragHandle = { DragHandle() },
                contentWindowInsets = {
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                },
                content = content
            )
        }
    }
    LaunchedEffect(state) { state.show() }
}

/** Material's own handle is only 32 dp wide, and TalkBack users tap it to close the sheet. */
@Composable
private fun DragHandle() {
    val label = stringResource(R.string.ds_sheet_handle)
    Box(
        modifier = Modifier.size(width = 72.dp, height = Sizes.touch).semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.size(width = 36.dp, height = 4.dp).background(MaterialTheme.colorScheme.outline, CircleShape))
    }
}

/**
 * The inside of a sheet: a title, content that scrolls, and an [action] that always stays in reach.
 * On a wide screen the same layout fills the second pane instead.
 */
@Composable
fun SheetLayout(
    title: String,
    supporting: String,
    modifier: Modifier = Modifier,
    action: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.xl),
            verticalArrangement = Arrangement.spacedBy(Spacing.xl)
        ) {
            SheetTitle(title, supporting)
            content()
        }
        SheetAction(action)
    }
}

/** The same layout around a list that can be long. */
@Composable
fun ListSheetLayout(
    title: String,
    supporting: String,
    modifier: Modifier = Modifier,
    action: @Composable ColumnScope.() -> Unit,
    content: LazyListScope.() -> Unit
) {
    Column(modifier.fillMaxWidth()) {
        LazyColumn(
            modifier = Modifier.weight(1f, fill = false),
            contentPadding = PaddingValues(horizontal = Spacing.xl),
            verticalArrangement = Arrangement.spacedBy(Spacing.s)
        ) {
            item { SheetTitle(title, supporting) }
            content()
        }
        SheetAction(action)
    }
}

@Composable
private fun SheetTitle(title: String, supporting: String) = Column {
    Text(
        title,
        style = MaterialTheme.typography.headlineSmall,
        modifier = Modifier.semantics { heading() }
    )
    Text(
        supporting,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun SheetAction(action: @Composable ColumnScope.() -> Unit) = Column(
    modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.xl, vertical = Spacing.l),
    content = action
)
