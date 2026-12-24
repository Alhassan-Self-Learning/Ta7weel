package com.ta7weel.feature.settings

import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performScrollTo
import com.ta7weel.core.designsystem.theme.Ta7weelTheme
import com.ta7weel.core.files.CrashReport
import com.ta7weel.core.model.FolderProblem
import com.ta7weel.core.settings.AppLanguage
import com.ta7weel.core.settings.LinkHistory
import com.ta7weel.core.settings.ThemeMode
import com.ta7weel.testing.ScreenVariant
import com.ta7weel.testing.VariantRule
import com.ta7weel.testing.assertAccessible
import com.ta7weel.testing.assertLooksLike
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

/** Draws the screen in each of its states and variants, and checks that each one is accessible. */
@RunWith(ParameterizedRobolectricTestRunner::class)
class SettingsScreenshotTest(private val case: Case, private val variant: ScreenVariant) {
    enum class Case(val fileName: String, val content: @Composable () -> Unit) {
        Ready("settings", { Screen() }),
        OldPhone("settings_android_10", { Screen(wallpaper = false) }),
        Folder("settings_folder", { Screen(sample.copy(folder = ChosenFolder("Converted"), keepLocation = true)) }),
        FolderLost("settings_folder_lost", {
            Screen(sample.copy(folder = ChosenFolder(null, FolderProblem.AccessLost)))
        }),
        FolderRefused("settings_folder_refused", { Screen(sample.copy(refused = FolderProblem.ReadOnly)) }),
        AllLicences("settings_licences", {
            LicencesScreen(licences().libraries(), onBack = {}, onOpen = {}, onSource = {})
        }),
        OneLicence("settings_licence", {
            val ffmpeg = licences().libraries().first()
            LicenceTextScreen(ffmpeg.name, licences().paragraphs(ffmpeg.texts), onBack = {})
        }),
        Downloads("settings_downloads", { Screen() }),
        AfterCrash("settings_after_crash", { Screen(sample.copy(hasCrashReport = true)) }),
        Privacy("settings_privacy", {
            val language = LocalConfiguration.current.locales[0].language
            PrivacyScreen(PrivacyPage.read(LocalContext.current.assets, language), onBack = {})
        }),
        Crash("settings_crash", { CrashScreen(CrashReportState.Saved(CrashReport(REPORT, savedAt = REPORT_TIME))) }),
        NoCrash("settings_crash_none", { CrashScreen(CrashReportState.None) })
    }

    @get:Rule(order = 0)
    val setUp = VariantRule(variant)

    @get:Rule(order = 1)
    val compose = createComposeRule()

    @Test
    fun looksRightAndIsAccessible() {
        compose.setContent { Ta7weelTheme { Surface { case.content() } } }
        // What is new after a crash is at the end of the settings.
        if (case == Case.AfterCrash) compose.onAllNodes(hasClickAction()).onLast().performScrollTo()
        // The switches are for keeping the place, for Wi-Fi and for updates, from the top.
        if (case == Case.Downloads) compose.onAllNodes(isToggleable()).onLast().performScrollTo()
        compose.assertLooksLike("${case.fileName}_${variant.suffix}")
        compose.assertAccessible()
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0} {1}")
        fun parameters() = Case.entries.flatMap { case -> ScreenVariant.entries.map { arrayOf(case, it) } }
    }
}

private const val REPORT_TIME = 1_798_113_600_000

private val REPORT = """
    Ta7weel 1.0.0 (100), com.ta7weel.app
    Android 15 (API 35), arm64-v8a
    Xiaomi 2201122G
    2026-12-24T12:00:00Z

    java.lang.IllegalStateException
    \tat com.ta7weel.feature.library.LibraryViewModel.open(LibraryViewModel.kt:42)
    \tat android.os.Handler.dispatchMessage(Handler.java:103)
    Caused by: java.io.IOException
    \tat com.ta7weel.core.files.InputReader.open(InputReader.kt:31)
""".trimIndent().replace("\\t", "\t")

@Composable
private fun CrashScreen(state: CrashReportState) = CrashReportScreen(state, onBack = {}, onShare = {}, onDelete = {})

@Composable
private fun licences() = Licences(LocalContext.current.assets)

private val sample = SettingsUiState(
    downloads = DownloadSettings(wifiOnly = true, parallel = 2, LinkHistory.ThirtyDays),
    files = 124,
    fileBytes = 1_260_000_000,
    unfinishedBytes = 38_600_000
)

@Composable
private fun Screen(state: SettingsUiState = sample, wallpaper: Boolean = true) = SettingsScreen(
    look = LookSettings(
        language = AppLanguage.System,
        theme = ThemeMode.System,
        wallpaperColors = false,
        wallpaperColorsAvailable = wallpaper,
        version = "0.2.0"
    ),
    state = state,
    onBack = {},
    lookActions = LookActions(),
    actions = SettingsActions()
)
