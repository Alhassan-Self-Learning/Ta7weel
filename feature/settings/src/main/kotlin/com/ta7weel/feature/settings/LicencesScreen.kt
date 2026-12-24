package com.ta7weel.feature.settings

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import com.ta7weel.core.designsystem.component.QuietButton
import com.ta7weel.core.designsystem.component.ScreenLayout
import com.ta7weel.core.designsystem.component.SectionTitle
import com.ta7weel.core.designsystem.theme.Sizes
import com.ta7weel.core.designsystem.theme.Spacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The public page of the project. */
internal const val SOURCE = "https://github.com/Alhassan-Self-Learning/Ta7weel"

/** The licence of the app, and of everything by others in it. */
@Composable
fun LicencesRoute(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val licences = remember(context) { Licences(context.assets) }
    val libraries by produceState(emptyList<Library>(), licences) {
        value = withContext(Dispatchers.IO) { licences.libraries() }
    }
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    val browser = LocalUriHandler.current
    val own = stringResource(R.string.settings_licences_own)
    val name = opened
    if (name == null) {
        LicencesScreen(libraries, onBack, onOpen = { opened = it?.name ?: own }, onSource = {
            try {
                browser.openUri(SOURCE)
            } catch (_: IllegalArgumentException) {
                // The phone has no browser. The address is in the text as well.
            }
        }, modifier)
    } else {
        val texts = libraries.find { it.name == name }?.texts ?: listOf(Licences.OWN)
        val paragraphs by produceState(emptyList<String>(), licences, texts) {
            value = withContext(Dispatchers.IO) { licences.paragraphs(texts) }
        }
        BackHandler { opened = null }
        LicenceTextScreen(name, paragraphs, onBack = { opened = null }, modifier)
    }
}

/** [onOpen] gets null for the licence of the app itself. */
@Composable
internal fun LicencesScreen(
    libraries: List<Library>,
    onBack: () -> Unit,
    onOpen: (Library?) -> Unit,
    onSource: () -> Unit,
    modifier: Modifier = Modifier
) {
    ScreenLayout(stringResource(R.string.settings_licences), modifier, onBack = onBack) {
        LazyColumn(
            modifier = Modifier.align(Alignment.CenterHorizontally).widthIn(max = Sizes.readableWidth).fillMaxWidth(),
            contentPadding = PaddingValues(
                start = Spacing.screen,
                end = Spacing.screen,
                top = Spacing.s,
                bottom = Spacing.xl
            ),
            verticalArrangement = Arrangement.spacedBy(Spacing.s)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    Body(R.string.settings_licences_body)
                    Text(SOURCE, style = MaterialTheme.typography.bodyMedium)
                    QuietButton(stringResource(R.string.settings_licences_source), onSource)
                    QuietButton(stringResource(R.string.settings_licences_read), { onOpen(null) })
                    SectionTitle(stringResource(R.string.settings_licences_others), Modifier.padding(top = Spacing.l))
                    Body(R.string.settings_licences_others_body)
                }
            }
            items(libraries, key = { it.name }) { library ->
                LibraryRow(library, onOpen = { onOpen(library) })
            }
        }
    }
}

@Composable
private fun LibraryRow(library: Library, onOpen: () -> Unit) {
    Surface(onOpen, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceBright) {
        Column(
            Modifier.fillMaxWidth().heightIn(min = Sizes.mainButton).padding(Spacing.m),
            verticalArrangement = Arrangement.Center
        ) {
            Text(library.name, style = MaterialTheme.typography.titleSmall)
            Text(
                library.licence,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun Body(@StringRes text: Int) = Text(stringResource(text), style = MaterialTheme.typography.bodyLarge)

/** Licences are legal texts, so they are shown as they were written: in English, from left to right. */
@Composable
internal fun LicenceTextScreen(
    title: String,
    paragraphs: List<String>,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    ScreenLayout(title, modifier, onBack = onBack) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            LazyColumn(
                modifier = Modifier.widthIn(max = Sizes.readableWidth).fillMaxWidth(),
                contentPadding = PaddingValues(Spacing.screen),
                verticalArrangement = Arrangement.spacedBy(Spacing.m)
            ) {
                items(paragraphs) { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }
}
