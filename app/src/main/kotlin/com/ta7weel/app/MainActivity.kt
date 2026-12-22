package com.ta7weel.app

import android.content.Context
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ta7weel.app.ui.SettingsActions
import com.ta7weel.app.ui.Ta7weelApp
import com.ta7weel.core.designsystem.theme.Ta7weelTheme
import com.ta7weel.core.settings.AppearanceSettings
import com.ta7weel.core.settings.LanguageSettings
import com.ta7weel.core.settings.ThemeMode
import com.ta7weel.feature.settings.SettingsUiState
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject
    lateinit var appearanceSettings: AppearanceSettings

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(LanguageSettings.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val appearance by appearanceSettings.appearance.collectAsStateWithLifecycle()
            val dark = when (appearance.theme) {
                ThemeMode.System -> isSystemInDarkTheme()
                ThemeMode.Light -> false
                ThemeMode.Dark -> true
            }
            // The icons in the status bar follow the theme of the app, which can differ from the phone's.
            DisposableEffect(dark) {
                val bars = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
                onDispose {}
            }
            Ta7weelTheme(darkTheme = dark, wallpaperColors = appearance.wallpaperColors) {
                Ta7weelApp(
                    settings = SettingsUiState(
                        language = LanguageSettings.current(this),
                        theme = appearance.theme,
                        wallpaperColors = appearance.wallpaperColors,
                        wallpaperColorsAvailable = Ta7weelTheme.supportsWallpaperColors,
                        version = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
                    ),
                    settingsActions = SettingsActions(
                        onLanguage = { LanguageSettings.set(this, it) },
                        onTheme = appearanceSettings::setTheme,
                        onWallpaperColors = appearanceSettings::setWallpaperColors,
                        onOpenGallery = galleryOpener(this)
                    )
                )
            }
        }
    }
}
