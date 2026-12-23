package com.ta7weel.feature.settings

import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import com.ta7weel.core.designsystem.theme.Ta7weelTheme
import com.ta7weel.core.settings.AppLanguage
import com.ta7weel.core.settings.LinkHistory
import com.ta7weel.core.settings.ThemeMode
import com.ta7weel.testing.ScreenVariant
import com.ta7weel.testing.VariantRule
import com.ta7weel.testing.assertAccessible
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

/** Draws the screen in each of its states and variants, and checks that each one is accessible. */
@RunWith(ParameterizedRobolectricTestRunner::class)
class SettingsScreenshotTest(private val case: Case, private val variant: ScreenVariant) {
    enum class Case(val fileName: String, val content: @Composable () -> Unit) {
        Ready("settings", { Screen(wallpaper = true) }),
        OldPhone("settings_android_10", { Screen(wallpaper = false) })
    }

    @get:Rule(order = 0)
    val setUp = VariantRule(variant)

    @get:Rule(order = 1)
    val compose = createComposeRule()

    @Test
    fun looksRightAndIsAccessible() {
        compose.setContent { Ta7weelTheme { Surface { case.content() } } }
        compose.onRoot().captureRoboImage("src/test/screenshots/${case.fileName}_${variant.suffix}.png")
        compose.assertAccessible()
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0} {1}")
        fun parameters() = Case.entries.flatMap { case -> ScreenVariant.entries.map { arrayOf(case, it) } }
    }
}

@Composable
private fun Screen(wallpaper: Boolean) = SettingsScreen(
    state = SettingsUiState(
        language = AppLanguage.System,
        theme = ThemeMode.System,
        wallpaperColors = false,
        wallpaperColorsAvailable = wallpaper,
        downloads = DownloadSettings(wifiOnly = true, parallel = 2, LinkHistory.ThirtyDays),
        version = "0.2.0"
    ),
    onBack = {},
    onLanguage = {},
    onTheme = {},
    onWallpaperColors = {},
    onDownloads = {},
    onBackgroundHelp = {},
    onOpenGallery = null,
    onOpenTestJobs = null
)
