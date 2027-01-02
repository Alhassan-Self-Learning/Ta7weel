package com.ta7weel.app.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.navigation3.ui.NavDisplay
import com.ta7weel.app.R
import com.ta7weel.app.navigation.BottomSheetSceneStrategy
import com.ta7weel.app.navigation.Destination
import com.ta7weel.app.navigation.Navigator
import com.ta7weel.app.navigation.Route
import com.ta7weel.app.navigation.TwoPaneSceneStrategy
import com.ta7weel.app.navigation.rememberNavigator
import com.ta7weel.core.designsystem.R as DesignR
import com.ta7weel.core.designsystem.component.RoundButton
import com.ta7weel.core.designsystem.theme.Sizes
import com.ta7weel.core.designsystem.theme.Spacing
import com.ta7weel.feature.activity.ActivityQuestions
import com.ta7weel.feature.intake.Incoming
import com.ta7weel.feature.intake.IntakeViewModel
import com.ta7weel.feature.intake.browser.BrowserViewModel
import com.ta7weel.feature.intake.rememberFilePickers
import com.ta7weel.feature.library.LibraryQuestions
import com.ta7weel.feature.settings.CrashQuestion
import com.ta7weel.feature.settings.LookActions
import com.ta7weel.feature.settings.LookSettings
import kotlinx.coroutines.launch

/** The whole app: a bar or rail to move between the destinations, and the open screens beside it. */
@Composable
fun Ta7weelApp(
    look: LookSettings,
    lookActions: LookActions,
    intake: IntakeViewModel,
    browser: BrowserViewModel,
    jobsAsked: Boolean = false,
    onJobsShown: () -> Unit = {},
    navigator: Navigator = rememberNavigator()
) {
    LaunchedEffect(jobsAsked) {
        if (jobsAsked) {
            navigator.showJobs()
            onJobsShown()
        }
    }
    val wide = LocalWindowInfo.current.containerDpSize.width >= Sizes.twoPaneWidth
    val snackbars = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val noPickerText = stringResource(R.string.app_no_picker)
    fun say(text: String) {
        scope.launch {
            snackbars.currentSnackbarData?.dismiss()
            snackbars.showSnackbar(text)
        }
    }
    val currentWide by rememberUpdatedState(wide)
    val currentContext by rememberUpdatedState(LocalContext.current)
    val currentLook by rememberUpdatedState(look)
    // The pickers and the screens need each other, and the pickers have to exist first.
    var receive: (Incoming) -> Unit by remember { mutableStateOf({}) }
    val pickers = rememberFilePickers(onPicked = { receive(it) }, onMissing = { say(noPickerText) })
    val currentPickers by rememberUpdatedState(pickers)
    val pickingFor = rememberSaveable { mutableStateOf<String?>(null) }
    val screens = remember(navigator) {
        AppScreens(
            navigator = navigator,
            wide = { currentWide },
            look = { currentLook },
            lookActions = lookActions,
            intake = intake,
            browser = browser,
            say = ::say,
            pickers = { currentPickers },
            pickingFor = pickingFor,
            started = { currentContext.getString(R.string.browser_started, it) }
        ).also { receive = it::receive }
    }

    // However it was left. Also at the start, for what stayed behind when Android ended the app.
    val isBrowsing = navigator.isOpen(Route.Browser)
    LaunchedEffect(isBrowsing) { if (!isBrowsing) browser.close() }
    LibraryQuestions(onMessage = ::say)
    ActivityQuestions()
    CrashQuestion(onOpen = { navigator.open(Route.CrashReport) })
    Surface(Modifier.fillMaxSize()) {
        if (wide) {
            Row(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
                Rail(navigator)
                Screens(screens, wide, snackbars, Modifier.weight(1f).windowInsetsPadding(BottomInsets))
            }
        } else {
            Column {
                // The browser has a bar of its own, and a page needs the room.
                val showsPage = navigator.current == Destination.Convert && isBrowsing
                // The bar below already leaves room for the system's own navigation.
                val content = Modifier.weight(1f)
                    .then(if (showsPage) Modifier else Modifier.consumeWindowInsets(WindowInsets.navigationBars))
                    .imePadding()
                Screens(screens, wide, snackbars, content)
                if (!showsPage) Bar(navigator)
            }
        }
    }
}

private val BottomInsets: WindowInsets
    @Composable get() = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)

@Composable
private fun Screens(screens: AppScreens, wide: Boolean, snackbars: SnackbarHostState, modifier: Modifier) {
    val fade = fadeIn(tween(FADE_MILLIS)) togetherWith fadeOut(tween(FADE_MILLIS))
    Box(modifier) {
        NavDisplay(
            backStack = screens.navigator.backStack,
            onBack = screens.navigator::back,
            sceneStrategies = remember(wide) {
                listOf(if (wide) TwoPaneSceneStrategy() else BottomSheetSceneStrategy())
            },
            transitionSpec = { fade },
            popTransitionSpec = { fade },
            predictivePopTransitionSpec = { fade },
            entryProvider = screens::entry
        )
        SnackbarHost(snackbars, Modifier.align(Alignment.BottomCenter))
    }
}

private const val FADE_MILLIS = 180

private enum class DestinationItem(
    val destination: Destination,
    @param:StringRes val label: Int,
    @param:DrawableRes val icon: Int,
    @param:DrawableRes val selectedIcon: Int
) {
    Convert(
        Destination.Convert,
        R.string.nav_convert,
        DesignR.drawable.ic_convert,
        DesignR.drawable.ic_convert_selected
    ),
    Activity(
        Destination.Activity,
        R.string.nav_activity,
        DesignR.drawable.ic_activity,
        DesignR.drawable.ic_activity_selected
    ),
    Library(
        Destination.Library,
        R.string.nav_library,
        DesignR.drawable.ic_library,
        DesignR.drawable.ic_library_selected
    )
}

@Composable
private fun Bar(navigator: Navigator) {
    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        DestinationItem.entries.forEach { item ->
            val selected = item.destination == navigator.current
            NavigationBarItem(
                selected = selected,
                onClick = { navigator.select(item.destination) },
                icon = { DestinationIcon(item, selected) },
                label = { Text(stringResource(item.label)) }
            )
        }
    }
}

@Composable
private fun Rail(navigator: Navigator) {
    NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Spacer(Modifier.height(Spacing.l))
        DestinationItem.entries.forEach { item ->
            val selected = item.destination == navigator.current
            NavigationRailItem(
                selected = selected,
                onClick = { navigator.select(item.destination) },
                icon = { DestinationIcon(item, selected) },
                label = { Text(stringResource(item.label)) }
            )
        }
    }
}

@Composable
private fun DestinationIcon(item: DestinationItem, selected: Boolean) {
    Icon(painterResource(if (selected) item.selectedIcon else item.icon), contentDescription = null)
}

/** Opens the settings from the top of each destination. */
@Composable
internal fun SettingsButton(navigator: Navigator) {
    RoundButton(
        DesignR.drawable.ic_settings,
        stringResource(R.string.nav_settings),
        onClick = { navigator.open(Route.Settings) }
    )
}
