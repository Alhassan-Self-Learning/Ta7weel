package com.ta7weel.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.ta7weel.app.ui.AppTheme
import com.ta7weel.app.ui.SettingsActions
import com.ta7weel.app.ui.Ta7weelApp
import com.ta7weel.core.designsystem.theme.Ta7weelTheme
import com.ta7weel.core.settings.AppSettings
import com.ta7weel.core.settings.AppearanceSettings
import com.ta7weel.core.settings.LanguageSettings
import com.ta7weel.core.settings.SettingsStore
import com.ta7weel.feature.intake.IntakeViewModel
import com.ta7weel.feature.settings.DownloadSettings
import com.ta7weel.feature.settings.SettingsUiState
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject
    lateinit var appearanceSettings: AppearanceSettings

    @Inject
    lateinit var settingsStore: SettingsStore

    private val intake: IntakeViewModel by viewModels()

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
            val stored by settingsStore.settings.collectAsStateWithLifecycle(AppSettings())
            AppTheme(appearance) {
                Ta7weelApp(
                    settings = SettingsUiState(
                        language = LanguageSettings.current(this),
                        theme = appearance.theme,
                        wallpaperColors = appearance.wallpaperColors,
                        wallpaperColorsAvailable = Ta7weelTheme.supportsWallpaperColors,
                        downloads = DownloadSettings(stored.wifiOnly, stored.parallelDownloads, stored.linkHistory),
                        version = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
                    ),
                    settingsActions = SettingsActions(
                        onLanguage = { LanguageSettings.set(this, it) },
                        onTheme = appearanceSettings::setTheme,
                        onWallpaperColors = appearanceSettings::setWallpaperColors,
                        onDownloads = ::save,
                        onOpenGallery = galleryOpener(this),
                        onOpenTestJobs = testJobsOpener(this)
                    ),
                    intake = intake,
                    jobsAsked = jobsAsked,
                    onJobsShown = { jobsAsked = false }
                )
            }
        }
    }

    private fun save(downloads: DownloadSettings) {
        lifecycleScope.launch {
            settingsStore.update {
                it.copy(
                    wifiOnly = downloads.wifiOnly,
                    parallelDownloads = downloads.parallel,
                    linkHistory = downloads.linkHistory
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
