package com.ta7weel.feature.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ta7weel.core.designsystem.component.EmptyState
import com.ta7weel.core.designsystem.component.ErrorState
import com.ta7weel.core.designsystem.component.FileTile
import com.ta7weel.core.designsystem.component.LoadingState
import com.ta7weel.core.designsystem.component.OptionChip
import com.ta7weel.core.designsystem.component.ScreenLayout
import com.ta7weel.core.designsystem.component.SectionTitle
import com.ta7weel.core.designsystem.theme.Spacing

/** Everything Ta7weel has made. It lives on the phone, so being offline changes nothing here. */
@Composable
fun LibraryScreen(
    state: LibraryUiState,
    onFile: (String) -> Unit,
    onChooseFiles: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    selectedFile: String? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    ScreenLayout(stringResource(R.string.library_title), modifier, actions = actions) {
        when (state) {
            LibraryUiState.Loading -> LoadingState(Modifier.padding(Spacing.s))

            LibraryUiState.Failed -> ErrorState(
                title = stringResource(R.string.library_error_title),
                body = stringResource(R.string.library_error_body),
                actionLabel = stringResource(R.string.library_retry),
                onAction = onRetry
            )

            is LibraryUiState.Ready -> if (state.groups.isEmpty()) {
                EmptyState(
                    title = stringResource(R.string.library_empty_title),
                    body = stringResource(R.string.library_empty_body),
                    actionLabel = stringResource(R.string.library_choose),
                    onAction = onChooseFiles
                )
            } else {
                Files(state, selectedFile, onFile)
            }
        }
    }
}

@Composable
private fun Files(state: LibraryUiState.Ready, selectedFile: String?, onFile: (String) -> Unit) {
    var filter by rememberSaveable { mutableStateOf(LibraryFilter.All) }
    val groups = state.groups
        .map { group -> group.copy(files = group.files.filter { filter.kind == null || it.kind == filter.kind }) }
        .filter { it.files.isNotEmpty() }

    LazyRow(
        modifier = Modifier.selectableGroup(),
        contentPadding = PaddingValues(horizontal = Spacing.screen),
        horizontalArrangement = Arrangement.spacedBy(Spacing.s)
    ) {
        items(LibraryFilter.entries) { OptionChip(stringResource(it.label), it == filter, { filter = it }) }
    }
    if (groups.isEmpty()) {
        EmptyState(stringResource(R.string.library_none_title), stringResource(R.string.library_none_body))
        return
    }
    // Large text gets wider tiles, so names stay readable.
    val tileWidth = 148.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.6f)
    LazyVerticalGrid(
        columns = GridCells.Adaptive(tileWidth),
        contentPadding = PaddingValues(horizontal = Spacing.m, vertical = Spacing.s),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs)
    ) {
        groups.forEach { group ->
            item(key = group.title, span = { GridItemSpan(maxLineSpan) }) {
                SectionTitle(
                    group.title,
                    Modifier.padding(start = Spacing.s, end = Spacing.s, top = Spacing.l, bottom = Spacing.xs)
                )
            }
            items(group.files, key = { it.id }) { file ->
                FileTile(
                    name = file.name,
                    format = file.format,
                    detail = file.detail,
                    kind = file.kind,
                    onClick = { onFile(file.id) },
                    selected = file.id == selectedFile,
                    missing = if (file.missing) stringResource(R.string.library_missing) else null
                )
            }
        }
    }
}
