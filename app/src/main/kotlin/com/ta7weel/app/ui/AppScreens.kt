package com.ta7weel.app.ui

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import com.ta7weel.feature.convert.ConvertRoute
import com.ta7weel.feature.convert.HomeRoute
import com.ta7weel.feature.intake.DownloadRoute
import com.ta7weel.feature.intake.FilePickers
import com.ta7weel.feature.intake.Incoming
import com.ta7weel.feature.intake.IntakeSheet
import com.ta7weel.feature.intake.IntakeState
import com.ta7weel.feature.intake.IntakeViewModel
import com.ta7weel.feature.library.FileAction
import com.ta7weel.feature.library.FileDetailScreen
import com.ta7weel.feature.library.LibrarySamples
import com.ta7weel.feature.library.LibraryScreen
import com.ta7weel.feature.settings.DownloadSettings
import com.ta7weel.feature.settings.SettingsScreen
import com.ta7weel.feature.settings.SettingsUiState

class SettingsActions(
    val onLanguage: (AppLanguage) -> Unit,
    val onTheme: (ThemeMode) -> Unit,
    val onWallpaperColors: (Boolean) -> Unit,
    val onDownloads: (DownloadSettings) -> Unit,
    val onOpenGallery: (() -> Unit)?,
    val onOpenTestJobs: (() -> Unit)?
)

/**
 * Connects each route to its screen. The library is made up until a later stage brings the real one.
 *
 * Navigation 3 keeps the entries for as long as the back stack stays the same. Anything that can change
 * meanwhile is therefore passed as a function and read inside the screen. A plain value would go stale.
 */
internal class AppScreens(
    val navigator: Navigator,
    private val wide: () -> Boolean,
    private val settings: () -> SettingsUiState,
    private val settingsActions: SettingsActions,
    private val intake: IntakeViewModel,
    private val pickers: () -> FilePickers,
    private val onNotReady: () -> Unit,
    /** The preset the user tapped, while a picker is open. It has to outlive the app, because Android may close it. */
    private val pickingFor: MutableState<String?>
) {
    fun entry(route: Route): NavEntry<Route> = when (route) {
        Route.Convert -> NavEntry(route, metadata = TwoPaneSceneStrategy.listPane()) { Convert() }

        is Route.Intake -> NavEntry(
            route,
            metadata = BottomSheetSceneStrategy.sheet() + TwoPaneSceneStrategy.detailPane()
        ) { Received(route.preset) }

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

    private fun chooseFiles(preset: String? = null) {
        pickingFor.value = preset
        pickers().chooseFiles()
    }

    private fun choosePhotos(preset: String? = null) {
        pickingFor.value = preset
        pickers().choosePhotos()
    }

    private fun convertAgain(files: List<Uri>) {
        pickingFor.value = null
        receive(Incoming.Files(files))
    }

    /** Opens the sheet for something the user picked or pasted. */
    fun receive(incoming: Incoming) {
        intake.open(incoming)
        navigator.select(Destination.Convert)
        navigator.open(Route.Intake(pickingFor.value.takeIf { incoming is Incoming.Files }))
        pickingFor.value = null
    }

    @Composable
    private fun Convert() = HomeRoute(
        offline = false,
        onChooseFiles = { chooseFiles() },
        onChoosePhotos = { choosePhotos() },
        onLink = { receive(Incoming.Text(it)) },
        onPreset = { id, anyFile -> if (anyFile) chooseFiles(id) else choosePhotos(id) },
        actions = { SettingsButton(navigator) }
    )

    @Composable
    private fun Received(preset: String?) {
        val state by intake.state.collectAsStateWithLifecycle()
        // Android closed the app in the background, and the permission for the files went with it.
        LaunchedEffect(state) { if (state == IntakeState.Empty) navigator.back() }
        IntakeSheet(
            state = state,
            onClose = navigator::back,
            modifier = if (wide()) Modifier.padding(top = Spacing.xl) else Modifier,
            download = { DownloadRoute(it.link, it.platform, onStarted = { follow() }, navigator::back) }
        ) { files, note ->
            ConvertRoute(
                files = files.files,
                note = note,
                onStarted = { follow() },
                onClose = navigator::back,
                preset = preset
            )
        }
    }

    /** The sheet closes at once, and the work goes on in Activity. */
    private fun follow() {
        navigator.back()
        navigator.select(Destination.Activity)
    }

    private fun openHelp() = navigator.open(Route.BackgroundHelp)

    @Composable
    private fun Activity() = ActivityRoute(
        onJob = { navigator.open(Route.JobDetail(it)) },
        onChooseFiles = { chooseFiles() },
        onConvertAgain = ::convertAgain,
        onHelp = ::openHelp,
        selectedJob = (navigator.backStack.last() as? Route.JobDetail)?.id?.takeIf { wide() },
        actions = { SettingsButton(navigator) }
    )

    @Composable
    private fun Job(id: String) = JobDetailRoute(id, detailBack, ::convertAgain, ::openHelp)

    @Composable
    private fun Library() = LibraryScreen(
        state = LibrarySamples.ready(),
        onFile = { navigator.open(Route.FileDetail(it)) },
        onChooseFiles = { chooseFiles() },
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
        onDownloads = settingsActions.onDownloads,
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
