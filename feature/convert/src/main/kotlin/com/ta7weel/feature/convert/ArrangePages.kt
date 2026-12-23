package com.ta7weel.feature.convert

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ta7weel.core.designsystem.R as DesignR
import com.ta7weel.core.designsystem.component.MainButton
import com.ta7weel.core.designsystem.component.QuietButton
import com.ta7weel.core.designsystem.format.rememberValueFormatter
import com.ta7weel.core.designsystem.theme.Spacing
import com.ta7weel.core.designsystem.theme.Ta7weelTheme
import com.ta7weel.engine.api.PagePick

/**
 * All pages of the new file. Tapping selects, and the buttons below change what is selected. A page can also be held
 * and dragged. The buttons can do everything that dragging can, for those who cannot drag.
 */
@Composable
internal fun ArrangePages(
    pages: PageList,
    /** New files can start only in a PDF, not in a list of pictures. */
    canStartFiles: Boolean,
    onChange: ((PageList) -> PageList) -> Unit,
    picture: suspend (PagePick, Int) -> Bitmap?,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) = Column(modifier.fillMaxWidth()) {
    Column(Modifier.padding(horizontal = Spacing.xl)) {
        Text(
            stringResource(R.string.convert_pages),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics { heading() }
        )
        Text(
            stringResource(R.string.convert_arrange_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    val grid = rememberLazyGridState()
    val drag = rememberGridDrag(grid, Spacing.xl) { id, place -> onChange { it.move(id, place) } }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(THUMBNAIL),
        modifier = Modifier.weight(1f, fill = false).fillMaxWidth().draggableItems(drag),
        state = grid,
        contentPadding = PaddingValues(horizontal = Spacing.xl, vertical = Spacing.l),
        horizontalArrangement = Arrangement.spacedBy(Spacing.m),
        verticalArrangement = Arrangement.spacedBy(Spacing.m)
    ) {
        itemsIndexed(pages.items, key = { _, item -> item.id }) { index, item ->
            PageTile(
                item = item,
                number = index + 1,
                startsFile = canStartFiles && index > 0 && item.pick.startsFile,
                onToggle = { onChange { it.toggle(item.id) } },
                picture = picture,
                // The held page follows the finger at once, and the others slide out of its way.
                modifier = if (drag.held ==
                    item.id
                ) {
                    Modifier.graphicsLayer { alpha = HELD_ALPHA }
                } else {
                    Modifier.animateItem()
                }
            )
        }
    }
    PageTools(pages, canStartFiles, onChange)
    MainButton(
        stringResource(R.string.convert_arrange_done),
        onDone,
        Modifier.fillMaxWidth().padding(horizontal = Spacing.xl, vertical = Spacing.l)
    )
}

@Composable
private fun PageTools(pages: PageList, canStartFiles: Boolean, onChange: ((PageList) -> PageList) -> Unit) = Row(
    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.xl),
    horizontalArrangement = Arrangement.spacedBy(Spacing.s)
) {
    if (pages.selected == 0) {
        QuietButton(stringResource(R.string.convert_select_all), { onChange { it.selectAll(true) } })
    } else {
        QuietButton(stringResource(R.string.convert_turn), { onChange { it.turnSelected() } })
        QuietButton(stringResource(R.string.convert_earlier), { onChange { it.moveEarlier() } })
        QuietButton(stringResource(R.string.convert_later), { onChange { it.moveLater() } })
        if (pages.selected < pages.items.size) {
            QuietButton(stringResource(R.string.convert_remove), { onChange { it.removeSelected() } })
        }
        if (canStartFiles && pages.canStartFile) {
            QuietButton(
                stringResource(if (pages.selectedStart) R.string.convert_start_undo else R.string.convert_start_here),
                { onChange { it.startFileAtSelected() } }
            )
        }
        QuietButton(stringResource(R.string.convert_select_none), { onChange { it.selectAll(false) } })
    }
    if (pages.isChanged) QuietButton(stringResource(R.string.convert_arrange_reset), { onChange { it.reset() } })
}

@Composable
private fun PageTile(
    item: PageItem,
    number: Int,
    startsFile: Boolean,
    onToggle: () -> Unit,
    picture: suspend (PagePick, Int) -> Bitmap?,
    modifier: Modifier = Modifier
) {
    val formats = Ta7weelTheme.formatColors
    val label = rememberValueFormatter().count(number)
    val spoken = stringResource(R.string.convert_page_spoken, label)
    val starts = stringResource(R.string.convert_page_starts)
    Column(
        modifier
            .clip(MaterialTheme.shapes.small)
            .toggleable(item.selected, role = Role.Checkbox) { onToggle() }
            .semantics { contentDescription = if (startsFile) "$spoken, $starts" else spoken }
            .border(
                if (item.selected) 3.dp else 1.dp,
                if (item.selected) formats.target else MaterialTheme.colorScheme.outlineVariant,
                MaterialTheme.shapes.small
            )
            .padding(Spacing.s),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.xs)
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(PAGE_SHAPE), contentAlignment = Alignment.Center) {
            Thumbnail(item.pick, picture)
            if (item.selected) {
                Icon(
                    painterResource(DesignR.drawable.ic_check),
                    contentDescription = null,
                    Modifier.align(Alignment.TopEnd).size(24.dp).background(formats.target, CircleShape).padding(3.dp),
                    tint = formats.onTarget
                )
            }
        }
        Text(label, Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.labelLarge)
        if (startsFile) {
            Text(
                starts,
                Modifier.clearAndSetSemantics {},
                style = MaterialTheme.typography.labelSmall,
                textAlign = TextAlign.Center
            )
        }
    }
}

/** Loaded when the page comes onto the screen. Scrolling past stops the loading. */
@Composable
private fun Thumbnail(pick: PagePick, picture: suspend (PagePick, Int) -> Bitmap?) {
    val width = with(LocalDensity.current) { THUMBNAIL.roundToPx() }
    val page = remember(pick.file, pick.page) { pick }
    val loaded by produceState<Bitmap?>(null, page, width) { value = picture(page, width) }
    val bitmap = loaded
    if (bitmap == null) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHighest))
    } else {
        Image(
            bitmap.asImageBitmap(),
            contentDescription = null,
            Modifier.fillMaxSize().graphicsLayer {
                rotationZ = pick.turn.degrees.toFloat()
                // A page that lies on its side has to fit into the same frame.
                val fits = if (pick.turn.degrees % 180 == 0) 1f else size.width / size.height
                scaleX = fits
                scaleY = fits
            },
            contentScale = ContentScale.Fit
        )
    }
}

private val THUMBNAIL = 96.dp
private const val PAGE_SHAPE = 0.707f
private const val HELD_ALPHA = 0.6f
