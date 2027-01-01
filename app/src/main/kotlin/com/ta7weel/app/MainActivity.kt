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
import com.ta7weel.app.ui.AppTheme
import com.ta7weel.app.ui.Ta7weelApp
import com.ta7weel.core.designsystem.theme.Ta7weelTheme
import com.ta7weel.core.settings.AppearanceSettings
import com.ta7weel.core.settings.LanguageSettings
import com.ta7weel.feature.intake.IntakeViewModel
import com.ta7weel.feature.intake.browser.BrowserViewModel
import com.ta7weel.feature.settings.LookActions
import com.ta7weel.feature.settings.LookSettings
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject
    lateinit var appearanceSettings: AppearanceSettings

    private val intake: IntakeViewModel by viewModels()
    private val browser: BrowserViewModel by viewModels()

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
            AppTheme(appearance) {
                Ta7weelApp(
                    look = LookSettings(
                        language = LanguageSettings.current(this),
                        theme = appearance.theme,
                        wallpaperColors = appearance.wallpaperColors,
                        wallpaperColorsAvailable = Ta7weelTheme.supportsWallpaperColors,
                        version = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
                    ),
                    lookActions = LookActions(
                        onLanguage = { LanguageSettings.set(this, it) },
                        onTheme = appearanceSettings::setTheme,
                        onWallpaperColors = appearanceSettings::setWallpaperColors,
                        onOpenGallery = galleryOpener(this),
                        onOpenTestJobs = testJobsOpener(this)
                    ),
                    intake = intake,
                    browser = browser,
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
