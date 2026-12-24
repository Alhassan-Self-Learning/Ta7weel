package com.ta7weel.app

import android.content.Context
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.ReportDrawnWhen
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ta7weel.app.ui.AppTheme
import com.ta7weel.core.designsystem.component.Ta7weelSheetWindow
import com.ta7weel.core.designsystem.component.rememberSheetState
import com.ta7weel.core.settings.AppearanceSettings
import com.ta7weel.core.settings.LanguageSettings
import com.ta7weel.feature.convert.ConvertRoute
import com.ta7weel.feature.intake.DownloadRoute
import com.ta7weel.feature.intake.Incoming
import com.ta7weel.feature.intake.IntakeSheet
import com.ta7weel.feature.intake.IntakeViewModel
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch

/**
 * The sheet that opens over another app when something is shared with Ta7weel.
 *
 * Any app can start it with anything, so what arrives is only read by [Incoming.from]. The permission for
 * shared files ends when this activity does. It therefore stays until the job system has opened them.
 */
@AndroidEntryPoint
class ShareActivity : ComponentActivity() {
    @Inject
    lateinit var appearanceSettings: AppearanceSettings
    private val intake: IntakeViewModel by viewModels()

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(LanguageSettings.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        intake.openOnce { Incoming.from(intent) }
        setContent {
            val appearance by appearanceSettings.appearance.collectAsStateWithLifecycle()
            AppTheme(appearance) { Sheet() }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Sheet() {
        val state by intake.state.collectAsStateWithLifecycle()
        val sheet = rememberSheetState()
        // For those who measure how long it takes. Android notes it as well.
        ReportDrawnWhen { sheet.isVisible }
        val scope = rememberCoroutineScope()
        val close: () -> Unit = {
            scope.launch {
                sheet.hide()
                finish()
            }
        }
        Ta7weelSheetWindow(onDismissRequest = ::finish, state = sheet) {
            val started: (String) -> Unit = { title ->
                Toast.makeText(this@ShareActivity, getString(R.string.share_started, title), Toast.LENGTH_LONG).show()
                close()
            }
            IntakeSheet(state, close, download = {
                DownloadRoute(it.link, it.platform, started, close)
            }) { files, note ->
                ConvertRoute(files = files.files, note = note, onStarted = started, onClose = close)
            }
        }
    }
}
