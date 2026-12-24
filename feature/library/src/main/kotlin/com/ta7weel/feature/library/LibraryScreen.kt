package com.ta7weel.feature.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import com.ta7weel.core.database.OutputEntity
import com.ta7weel.core.designsystem.R as DesignR
import com.ta7weel.core.designsystem.component.EmptyState
import com.ta7weel.core.designsystem.component.ErrorState
import com.ta7weel.core.designsystem.component.FileTile
import com.ta7weel.core.designsystem.component.LoadingState
import com.ta7weel.core.designsystem.component.MoreMenu
import com.ta7weel.core.designsystem.component.Notice
import com.ta7weel.core.designsystem.component.OptionChip
import com.ta7weel.core.designsystem.component.RoundButton
import com.ta7weel.core.designsystem.component.ScreenLayout
import com.ta7weel.core.designsystem.component.SearchField
import com.ta7weel.core.designsystem.component.SectionTitle
import com.ta7weel.core.designsystem.theme.Spacing

/**
 * Everything Ta7weel has saved. It lives on the phone, so being offline changes nothing here.
 *
 * While files are ticked, the title counts them and the actions are for all of them.
 */
@Composable
fun LibraryScreen(
    state: LibraryUiState,
    onView: (LibraryView) -> Unit,
    onTick: (Set<String>?) -> Unit,
    onFile: (String) -> Unit,
    onAction: (FileAction, List<OutputEntity>) -> Unit,
    onChooseFiles: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    /** How many of how many files are being moved. */
    moving: Pair<Int, Int>? = null,
    selectedFile: String? = null,
    thumbnail: @Composable (OutputEntity) -> ImageBitmap? = { null },
    actions: @Composable RowScope.() -> Unit = {}
) {
    val texts = rememberLibraryTexts()
    val ready = state as? LibraryUiState.Ready
    val tickedFiles = remember(ready) { ready?.tickedFiles.orEmpty() }
    val isTicking = ready?.ticked != null
    BackHandler(enabled = isTicking) { onTick(null) }
    BackHandler(enabled = !isTicking && ready?.view?.search != null) {
        ready?.view?.let { onView(it.copy(search = null)) }
    }
    ScreenLayout(
        title = if (isTicking) texts.files(tickedFiles.size) else stringResource(R.string.library_title),
        modifier = modifier,
        onBack = if (isTicking) ({ onTick(null) }) else null,
        actions = {
            when {
                ready == null -> actions()

                isTicking -> TickedActions(
                    files = tickedFiles,
                    available = remember(ready) { actionsFor(tickedFiles, ready.readable) },
                    onAction = onAction,
                    onTickAll = { onTick(ready.files.map { it.id }.toSet()) }
                )

                else -> {
                    if (ready.items.isNotEmpty() || ready.isNarrowed) ListActions(ready, onView, onTick)
                    actions()
                }
            }
        }
    ) {
        if (moving != null) {
            Notice(
                texts.moving(moving.first, moving.second),
                DesignR.drawable.ic_folder,
                Modifier.padding(horizontal = Spacing.screen).padding(bottom = Spacing.s)
            )
        }
        when (state) {
            LibraryUiState.Loading -> LoadingState(Modifier.padding(Spacing.s))

            LibraryUiState.Failed -> ErrorState(
                title = stringResource(R.string.library_error_title),
                body = stringResource(R.string.library_error_body),
                actionLabel = stringResource(R.string.library_retry),
                onAction = onRetry
            )

            is LibraryUiState.Ready -> if (state.items.isEmpty() && !state.isNarrowed && state.view.search == null) {
                EmptyState(
                    title = stringResource(R.string.library_empty_title),
                    body = stringResource(R.string.library_empty_body),
                    actionLabel = stringResource(R.string.library_choose),
                    onAction = onChooseFiles
                )
            } else {
                state.view.search?.let { text ->
                    SearchField(
                        text = text,
                        label = stringResource(R.string.library_search_label),
                        closeLabel = stringResource(R.string.library_search_close),
                        onChange = { onView(state.view.copy(search = it)) },
                        modifier = Modifier.padding(horizontal = Spacing.screen).padding(bottom = Spacing.s)
                    )
                }
                Filters(state.view.filter) { onView(state.view.copy(filter = it)) }
                if (state.items.isEmpty()) {
                    val searched = !state.view.search.isNullOrBlank()
                    EmptyState(
                        stringResource(if (searched) R.string.library_not_found_title else R.string.library_none_title),
                        stringResource(if (searched) R.string.library_not_found_body else R.string.library_none_body)
                    )
                } else {
                    Files(state, texts, selectedFile, thumbnail, onFile, onTick)
                }
            }
        }
    }
}

@Composable
private fun ListActions(state: LibraryUiState.Ready, onView: (LibraryView) -> Unit, onTick: (Set<String>?) -> Unit) {
    val view = state.view
    if (view.search == null) {
        RoundButton(
            DesignR.drawable.ic_search,
            stringResource(R.string.library_search),
            { onView(view.copy(search = "")) }
        )
    }
    MoreMenu(stringResource(R.string.library_more)) {
        Title(stringResource(R.string.library_sort))
        LibrarySort.entries.forEach { sort ->
            Choice(stringResource(sort.label), sort == view.sort, { onView(view.copy(sort = sort)) })
        }
        HorizontalDivider()
        Item(stringResource(R.string.library_choose_several), { onTick(emptySet()) })
    }
}

/** The two that are needed most are buttons, and the others are in the menu. */
@Composable
private fun TickedActions(
    files: List<OutputEntity>,
    available: List<FileAction>,
    onAction: (FileAction, List<OutputEntity>) -> Unit,
    onTickAll: () -> Unit
) {
    val inBar = listOf(FileAction.Share, FileAction.Delete, FileAction.RemoveFromList)
    available.filter { it in inBar }.forEach { action ->
        RoundButton(action.icon, stringResource(action.label), { onAction(action, files) })
    }
    MoreMenu(stringResource(R.string.library_more)) {
        Item(stringResource(R.string.library_tick_all), onTickAll)
        available.filterNot { it in inBar }.forEach { action ->
            Item(stringResource(action.label), { onAction(action, files) }, action.icon)
        }
    }
}

@Composable
private fun Filters(selected: LibraryFilter, onFilter: (LibraryFilter) -> Unit) = LazyRow(
    modifier = Modifier.selectableGroup(),
    contentPadding = PaddingValues(horizontal = Spacing.screen),
    horizontalArrangement = Arrangement.spacedBy(Spacing.s)
) {
    items(LibraryFilter.entries) { OptionChip(stringResource(it.label), it == selected, { onFilter(it) }) }
}

@Composable
private fun Files(
    state: LibraryUiState.Ready,
    texts: LibraryTexts,
    selectedFile: String?,
    thumbnail: @Composable (OutputEntity) -> ImageBitmap?,
    onFile: (String) -> Unit,
    onTick: (Set<String>?) -> Unit
) {
    // Large text gets wider tiles, so names stay readable.
    val tileWidth = 148.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.6f)
    val chooseLabel = stringResource(R.string.library_choose_several)
    LazyVerticalGrid(
        columns = GridCells.Adaptive(tileWidth),
        contentPadding = PaddingValues(horizontal = Spacing.m, vertical = Spacing.s),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs)
    ) {
        items(
            state.items,
            key = { it.key },
            span = { GridItemSpan(if (it is LibraryItem.Header) maxLineSpan else 1) },
            contentType = { it is LibraryItem.Header }
        ) { item ->
            when (item) {
                is LibraryItem.Header -> SectionTitle(
                    texts.period(item.period),
                    Modifier.padding(start = Spacing.s, end = Spacing.s, top = Spacing.l, bottom = Spacing.xs)
                )

                is LibraryItem.File -> {
                    val id = item.file.id
                    val file = remember(item.file, texts) { texts.file(item.file) }
                    val ticked = state.ticked
                    val toggle = {
                        onTick(
                            if (id in
                                ticked.orEmpty()
                            ) {
                                ticked.orEmpty() - id
                            } else {
                                ticked.orEmpty() + id
                            }
                        )
                    }
                    FileTile(
                        name = file.name,
                        format = file.format,
                        detail = file.detail,
                        kind = file.kind,
                        onClick = { if (ticked == null) onFile(id) else toggle() },
                        selected = id == selectedFile,
                        missing = if (file.missing) stringResource(R.string.library_missing) else null,
                        picture = thumbnail(item.file),
                        ticked = ticked?.contains(id),
                        onLongClick = toggle,
                        onLongClickLabel = chooseLabel.takeIf { ticked == null }
                    )
                }
            }
        }
    }
}

internal val FileAction.label: Int
    get() = when (this) {
        FileAction.Open -> R.string.library_open
        FileAction.Share -> R.string.library_share
        FileAction.ConvertAgain -> R.string.library_convert_again
        FileAction.Rename -> R.string.library_rename
        FileAction.Move -> R.string.library_move
        FileAction.Delete -> R.string.library_delete
        FileAction.RemoveFromList -> R.string.library_remove
    }

internal val FileAction.icon: Int
    get() = when (this) {
        FileAction.Open -> DesignR.drawable.ic_open
        FileAction.Share -> DesignR.drawable.ic_share
        FileAction.ConvertAgain -> DesignR.drawable.ic_convert
        FileAction.Rename -> DesignR.drawable.ic_rename
        FileAction.Move -> DesignR.drawable.ic_folder
        FileAction.Delete -> DesignR.drawable.ic_delete
        FileAction.RemoveFromList -> DesignR.drawable.ic_close
    }
