package com.ta7weel.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.navigation3.runtime.NavEntry
import com.ta7weel.app.R
import com.ta7weel.app.navigation.BottomSheetSceneStrategy
import com.ta7weel.app.navigation.Destination
import com.ta7weel.app.navigation.Navigator
import com.ta7weel.app.navigation.Route
import com.ta7weel.app.navigation.TwoPaneSceneStrategy
import com.ta7weel.core.designsystem.component.EmptyState
import com.ta7weel.core.designsystem.theme.Spacing
import com.ta7weel.core.settings.AppLanguage
import com.ta7weel.core.settings.ThemeMode
import com.ta7weel.feature.activity.ActivityRoute
import com.ta7weel.feature.activity.BackgroundHelpRoute
import com.ta7weel.feature.activity.JobDetailRoute
import com.ta7weel.feature.convert.ConvertOptions
import com.ta7weel.feature.convert.ConvertSamples
import com.ta7weel.feature.convert.ConvertScreen
import com.ta7weel.feature.library.FileAction
import com.ta7weel.feature.library.FileDetailScreen
import com.ta7weel.feature.library.LibrarySamples
import com.ta7weel.feature.library.LibraryScreen
import com.ta7weel.feature.settings.SettingsScreen
import com.ta7weel.feature.settings.SettingsUiState

class SettingsActions(
    val onLanguage: (AppLanguage) -> Unit,
    val onTheme: (ThemeMode) -> Unit,
    val onWallpaperColors: (Boolean) -> Unit,
    val onOpenGallery: (() -> Unit)?,
    val onOpenTestJobs: (() -> Unit)?
)

/**
 * Connects each route to its screen. Convert and Library are made up until later stages bring the real thing.
 *
 * Navigation 3 keeps the entries for as long as the back stack stays the same. Anything that can change
 * meanwhile is therefore passed as a function and read inside the screen. A plain value would go stale.
 */
internal class AppScreens(
    val navigator: Navigator,
    private val wide: () -> Boolean,
    private val settings: () -> SettingsUiState,
    private val settingsActions: SettingsActions,
    private val onNotReady: () -> Unit
) {
    fun entry(route: Route): NavEntry<Route> = when (route) {
        Route.Convert -> NavEntry(route, metadata = TwoPaneSceneStrategy.listPane()) { Convert() }

        Route.ConvertOptions -> NavEntry(
            route,
            metadata = BottomSheetSceneStrategy.sheet() + TwoPaneSceneStrategy.detailPane()
        ) { Options() }

        Route.Activity -> NavEntry(
            route,
            metadata = TwoPaneSceneStrategy.listPane { Placeholder(R.string.pane_job_title, R.string.pane_job_body) }
        ) { Activity() }

        is Route.JobDetail -> NavEntry(route, metadata = TwoPaneSceneStrategy.detailPane()) { Job(route.id) }

        Route.Library -> NavEntry(
            route,
            metadata = TwoPaneSceneStrategy.listPane { Placeholder(R.string.pane_file_title, R.string.pane_file_body) }
        ) { Library() }

        is Route.FileDetail -> NavEntry(route, metadata = TwoPaneSceneStrategy.detailPane()) { File(route.id) }

        Route.Settings -> NavEntry(route) { Settings() }

        Route.BackgroundHelp -> NavEntry(route) { BackgroundHelpRoute(navigator::back) }
    }

    /** In two panes the list stays visible, so its detail needs no way back. */
    private val detailBack: (() -> Unit)? get() = if (wide()) null else navigator::back

    private fun chooseFiles() {
        navigator.select(Destination.Convert)
        navigator.open(Route.ConvertOptions)
    }

    @Composable
    private fun Convert() = ConvertScreen(
        state = ConvertSamples.ready(),
        offline = false,
        onChooseFiles = ::chooseFiles,
        onPaste = onNotReady,
        onPreset = { chooseFiles() },
        onRetry = {},
        actions = { SettingsButton(navigator) }
    )

    @Composable
    private fun Options() = ConvertOptions(
        options = ConvertSamples.options(),
        // The sheet closes at once, and the work goes on in Activity.
        onConvert = {
            navigator.back()
            navigator.select(Destination.Activity)
        },
        modifier = if (wide()) Modifier.padding(top = Spacing.xl) else Modifier
    )

    private fun openHelp() = navigator.open(Route.BackgroundHelp)

    @Composable
    private fun Activity() = ActivityRoute(
        onJob = { navigator.open(Route.JobDetail(it)) },
        onChooseFiles = ::chooseFiles,
        onHelp = ::openHelp,
        selectedJob = (navigator.backStack.last() as? Route.JobDetail)?.id?.takeIf { wide() },
        actions = { SettingsButton(navigator) }
    )

    @Composable
    private fun Job(id: String) = JobDetailRoute(id, detailBack, ::openHelp)

    @Composable
    private fun Library() = LibraryScreen(
        state = LibrarySamples.ready(),
        onFile = { navigator.open(Route.FileDetail(it)) },
        onChooseFiles = ::chooseFiles,
        onRetry = {},
        selectedFile = (navigator.backStack.last() as? Route.FileDetail)?.id?.takeIf { wide() },
        actions = { SettingsButton(navigator) }
    )

    @Composable
    private fun File(id: String) {
        val file = LibrarySamples.ready().file(id) ?: return
        FileDetailScreen(
            file,
            detailBack,
            onAction = { if (it == FileAction.ConvertAgain) chooseFiles() else onNotReady() }
        )
    }

    @Composable
    private fun Settings() = SettingsScreen(
        state = settings(),
        onBack = navigator::back,
        onLanguage = settingsActions.onLanguage,
        onTheme = settingsActions.onTheme,
        onWallpaperColors = settingsActions.onWallpaperColors,
        onBackgroundHelp = ::openHelp,
        onOpenGallery = settingsActions.onOpenGallery,
        onOpenTestJobs = settingsActions.onOpenTestJobs
    )
}

/** The second pane before anything is chosen. */
@Composable
private fun Placeholder(title: Int, body: Int) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        EmptyState(stringResource(title), stringResource(body))
    }
}
