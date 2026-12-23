package com.ta7weel.feature.settings

import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.ta7weel.core.designsystem.theme.Ta7weelTheme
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
        })
    }

    @get:Rule(order = 0)
    val setUp = VariantRule(variant)

    @get:Rule(order = 1)
    val compose = createComposeRule()

    @Test
    fun looksRightAndIsAccessible() {
        compose.setContent { Ta7weelTheme { Surface { case.content() } } }
        compose.assertLooksLike("${case.fileName}_${variant.suffix}")
        compose.assertAccessible()
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0} {1}")
        fun parameters() = Case.entries.flatMap { case -> ScreenVariant.entries.map { arrayOf(case, it) } }
    }
}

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
