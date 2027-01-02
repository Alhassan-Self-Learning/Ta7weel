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
import com.ta7weel.feature.intake.browser.BrowserRoute
import com.ta7weel.feature.intake.browser.BrowserViewModel
import com.ta7weel.feature.intake.browser.PageRoute
import com.ta7weel.feature.library.FileDetailRoute
import com.ta7weel.feature.library.LibraryRoute
import com.ta7weel.feature.settings.CrashReportRoute
import com.ta7weel.feature.settings.LicencesRoute
import com.ta7weel.feature.settings.LookActions
import com.ta7weel.feature.settings.LookSettings
import com.ta7weel.feature.settings.PrivacyRoute
import com.ta7weel.feature.settings.SettingsRoute

/**
 * Connects each route to its screen.
 *
 * Navigation 3 keeps the entries for as long as the back stack stays the same. Anything that can change
 * meanwhile is therefore passed as a function and read inside the screen. A plain value would go stale.
 */
internal class AppScreens(
    val navigator: Navigator,
    private val wide: () -> Boolean,
    private val look: () -> LookSettings,
    private val lookActions: LookActions,
    private val intake: IntakeViewModel,
    private val browser: BrowserViewModel,
    private val say: (String) -> Unit,
    private val pickers: () -> FilePickers,
    /** The preset the user tapped, while a picker is open. It has to outlive the app, because Android may close it. */
    private val pickingFor: MutableState<String?>,
    /** Says that the download with this title has started. */
    private val started: (String) -> String
) {
    fun entry(route: Route): NavEntry<Route> = when (route) {
        Route.Convert -> NavEntry(route, metadata = TwoPaneSceneStrategy.listPane()) { Convert() }

        is Route.Intake -> NavEntry(
            route,
            metadata = BottomSheetSceneStrategy.sheet() + TwoPaneSceneStrategy.detailPane()
        ) { Received(route.preset) }

        // The list beside which the sheet opens on a wide screen.
        Route.Browser -> NavEntry(route, metadata = TwoPaneSceneStrategy.listPane()) { Browser() }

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

        Route.Licences -> NavEntry(route) { LicencesRoute(navigator::back) }

        Route.Privacy -> NavEntry(route) { PrivacyRoute(navigator::back) }

        Route.CrashReport -> NavEntry(route) { CrashReportRoute(navigator::back) }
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
        onBrowse = { navigator.open(Route.Browser) },
        onPreset = { id, anyFile -> if (anyFile) chooseFiles(id) else choosePhotos(id) },
        actions = { SettingsButton(navigator) }
    )

    @Composable
    private fun Browser() = BrowserRoute(
        browser,
        onFound = ::receiveInBrowser,
        onHint = say,
        onClose = navigator::back
    )

    /** The page stays behind the sheet. */
    private fun receiveInBrowser(incoming: Incoming) {
        intake.open(incoming)
        navigator.open(Route.Intake())
    }

    @Composable
    private fun Received(preset: String?) {
        val state by intake.state.collectAsStateWithLifecycle()
        // Android closed the app in the background, and the permission for the files went with it.
        LaunchedEffect(state) { if (state == IntakeState.Empty) navigator.back() }
        IntakeSheet(
            state = state,
            onClose = navigator::back,
            modifier = if (wide()) Modifier.padding(top = Spacing.xl) else Modifier,
            page = {
                PageRoute(it, onPost = { post -> intake.open(Incoming.Text(post.address)) }, onStarted = ::follow)
            },
            download = { DownloadRoute(it.link, it.platform, onStarted = ::follow, navigator::back) }
        ) { files, note ->
            ConvertRoute(
                files = files.files,
                note = note,
                onStarted = ::follow,
                onClose = navigator::back,
                preset = preset
            )
        }
    }

    /** The sheet closes at once, and the work goes on in Activity. Someone who is browsing stays on the page. */
    private fun follow(title: String) {
        navigator.back()
        if (navigator.backStack.last() == Route.Browser) {
            say(started(title))
        } else {
            navigator.select(Destination.Activity)
        }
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
    private fun Job(id: String) = JobDetailRoute(id, detailBack, onGone = navigator::back, ::convertAgain, ::openHelp)

    @Composable
    private fun Library() = LibraryRoute(
        onFile = { navigator.open(Route.FileDetail(it)) },
        onChooseFiles = ::chooseFiles,
        onConvertAgain = ::convertAgain,
        selectedFile = (navigator.backStack.last() as? Route.FileDetail)?.id?.takeIf { wide() },
        actions = { SettingsButton(navigator) }
    )

    @Composable
    private fun File(id: String) = FileDetailRoute(id, detailBack, onGone = navigator::back, ::convertAgain)

    @Composable
    private fun Settings() = SettingsRoute(
        look(),
        lookActions,
        onBack = navigator::back,
        ::openHelp,
        onLicences = { navigator.open(Route.Licences) },
        onPrivacy = { navigator.open(Route.Privacy) },
        onCrashReport = { navigator.open(Route.CrashReport) }
    )
}

/** The second pane before anything is chosen. */
@Composable
private fun Placeholder(title: Int, body: Int) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        EmptyState(stringResource(title), stringResource(body))
    }
}
