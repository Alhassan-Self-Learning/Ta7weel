package com.ta7weel.feature.intake.browser

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import com.ta7weel.core.designsystem.R as DesignR
import com.ta7weel.core.designsystem.component.ListSheetLayout
import com.ta7weel.core.designsystem.component.MainButton
import com.ta7weel.core.designsystem.component.QuietButton
import com.ta7weel.core.designsystem.component.RoundButton
import com.ta7weel.core.designsystem.component.SectionTitle
import com.ta7weel.core.designsystem.component.SheetLayout
import com.ta7weel.core.designsystem.component.SwitchRow
import com.ta7weel.core.designsystem.format.rememberValueFormatter
import com.ta7weel.core.designsystem.theme.Sizes
import com.ta7weel.core.designsystem.theme.Spacing
import com.ta7weel.core.settings.Place
import com.ta7weel.feature.intake.R
import com.ta7weel.source.api.Link

@Composable
internal fun TabsSheet(
    tabs: List<TabLabel>,
    onSelect: (Int) -> Unit,
    onClose: (Int) -> Unit,
    onNew: () -> Unit,
    modifier: Modifier = Modifier
) = ListSheetLayout(
    title = stringResource(R.string.browser_tabs_title),
    supporting = pluralStringResource(
        R.plurals.browser_tabs_open,
        tabs.size,
        rememberValueFormatter().count(tabs.size)
    ),
    modifier = modifier,
    action = { MainButton(stringResource(R.string.browser_new_tab), onNew, Modifier.fillMaxWidth()) }
) {
    items(tabs, key = { it.id }) { tab ->
        PageRow(
            tab.title,
            tab.address.orEmpty(),
            { onSelect(tab.id) },
            R.string.browser_tab_close,
            { onClose(tab.id) },
            isMarked = tab.isFront
        )
    }
}

/** The bookmarks, and below them the pages that were visited, when the user wants such a list. */
@Composable
internal fun PlacesSheet(
    places: PlacesState,
    onOpen: (String) -> Unit,
    onRemove: (String) -> Unit,
    onKeepVisited: (Boolean) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) = ListSheetLayout(
    title = stringResource(R.string.browser_bookmarks),
    supporting = stringResource(
        if (places.bookmarks.isEmpty()) R.string.browser_bookmarks_none else R.string.browser_bookmarks_body
    ),
    modifier = modifier,
    action = {}
) {
    places(places.bookmarks, "bookmark", onOpen, onRemove)
    item { SectionTitle(stringResource(R.string.browser_visited), Modifier.padding(top = Spacing.l)) }
    item {
        SwitchRow(
            stringResource(R.string.browser_visited_keep),
            stringResource(R.string.browser_visited_keep_body),
            places.keepsVisited,
            onKeepVisited
        )
    }
    places(places.visited, "visited", onOpen, onRemove = null)
    if (places.visited.isNotEmpty()) {
        item { QuietButton(stringResource(R.string.browser_visited_clear), onClear, Modifier.fillMaxWidth()) }
    }
}

private fun LazyListScope.places(
    all: List<Place>,
    key: String,
    onOpen: (String) -> Unit,
    onRemove: ((String) -> Unit)?
) = items(all, key = { "$key ${it.address}" }) { place ->
    PageRow(
        place.title,
        place.address,
        { onOpen(place.address) },
        R.string.browser_bookmark_remove_one,
        onRemove?.let { { it(place.address) } }
    )
}

/** What can be done with a link or a picture of the page. */
@Composable
internal fun PressedSheet(
    pressed: Pressed,
    actions: BrowserActions,
    onCopy: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val address = pressed.link ?: pressed.picture ?: return
    SheetLayout(
        title = "\u2068${hostOf(address)}\u2069",
        // Signed links fill several screens.
        supporting = "\u2068${address.take(LONGEST_ADDRESS)}\u2069",
        modifier = modifier,
        action = {}
    ) {
        Column(Modifier.padding(bottom = Spacing.l), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            pressed.picture?.let {
                Choice(R.string.browser_pressed_picture, DesignR.drawable.ic_image) { actions.downloadPicture(it) }
            }
            pressed.link?.let {
                Choice(R.string.browser_pressed_link, DesignR.drawable.ic_download) { actions.downloadLink(it) }
                Choice(R.string.browser_pressed_tab, DesignR.drawable.ic_open) { actions.openInNewTab(it) }
            }
            Choice(R.string.browser_pressed_copy, DesignR.drawable.ic_link) { onCopy(address) }
        }
    }
}

@Composable
private fun Choice(label: Int, icon: Int, onClick: () -> Unit) =
    QuietButton(stringResource(label), onClick, Modifier.fillMaxWidth(), icon)

/** A page that can be opened with a tap, and a button that takes it off the list. */
@Composable
private fun PageRow(
    title: String?,
    address: String,
    onClick: () -> Unit,
    removeLabel: Int,
    onRemove: (() -> Unit)?,
    isMarked: Boolean = false
) {
    val host = hostOf(address)
    val name = title?.takeIf(String::isNotBlank) ?: host
    Surface(
        shape = MaterialTheme.shapes.large,
        color = if (isMarked) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceBright
        }
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = Sizes.mainButton),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            Column(
                Modifier
                    .weight(1f)
                    .semantics { if (isMarked) selected = true }
                    .clickable(onClick = onClick)
                    .heightIn(min = Sizes.touch)
                    .padding(horizontal = Spacing.l, vertical = Spacing.m),
                verticalArrangement = Arrangement.Center
            ) {
                // Written by the site, in any language.
                Text(
                    name,
                    Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.titleSmall.copy(textDirection = TextDirection.Content),
                    textAlign = if (isRtl) TextAlign.Right else TextAlign.Left,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (name != host) {
                    Text(
                        "\u2068$host\u2069",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (onRemove != null) {
                RoundButton(DesignR.drawable.ic_close, stringResource(removeLabel, name), onRemove)
            }
        }
    }
}

internal fun hostOf(address: String) = Link.parse(address)?.host?.removePrefix("www.") ?: address

private const val LONGEST_ADDRESS = 200
