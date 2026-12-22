package com.ta7weel.app

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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

    /** True from a tap on a notification until the list of jobs is open. */
    private var jobsAsked by mutableStateOf(false)

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(LanguageSettings.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A screen that is restored already is where the user left it.
        if (savedInstanceState == null) jobsAsked = intent.action == ACTION_SHOW_JOBS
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
                        onOpenGallery = galleryOpener(this),
                        onOpenTestJobs = testJobsOpener(this)
                    ),
                    jobsAsked = jobsAsked,
                    onJobsShown = { jobsAsked = false }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == ACTION_SHOW_JOBS) jobsAsked = true
    }

    companion object {
        private const val ACTION_SHOW_JOBS = "com.ta7weel.app.SHOW_JOBS"

        /** Opens the list of jobs, in the app that is already open if there is one. */
        fun showJobs(context: Context): Intent = Intent(context, MainActivity::class.java)
            .setAction(ACTION_SHOW_JOBS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }
}
