package com.ta7weel.app

import android.content.Context
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ta7weel.core.designsystem.component.MainButton
import com.ta7weel.core.designsystem.component.QuietButton
import com.ta7weel.core.designsystem.component.ScreenLayout
import com.ta7weel.core.designsystem.component.SectionTitle
import com.ta7weel.core.designsystem.format.rememberValueFormatter
import com.ta7weel.core.designsystem.theme.Sizes
import com.ta7weel.core.designsystem.theme.Spacing
import com.ta7weel.core.designsystem.theme.Ta7weelTheme
import com.ta7weel.core.settings.LanguageSettings

/** Measures this phone against the goals of the blueprint, and shows the numbers. speed.py starts it with adb too. */
class SpeedTestActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(LanguageSettings.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (savedInstanceState == null) {
            when (intent.getStringExtra("do")) {
                "convert" -> SpeedTest.start(this, SpeedTest::runAll)
                "fill" -> SpeedTest.start(this) { it.fillLibrary() }
                "empty" -> SpeedTest.start(this) { it.emptyLibrary() }
            }
        }
        setContent { Ta7weelTheme { Content() } }
    }

    @Composable
    private fun Content() {
        val busy by SpeedTest.isBusy.collectAsStateWithLifecycle()
        Surface {
            ScreenLayout(stringResource(R.string.speed_title), onBack = ::finish) {
                Column(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .widthIn(max = Sizes.readableWidth)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .navigationBarsPadding()
                        .padding(horizontal = Spacing.screen)
                        .padding(bottom = Spacing.xl),
                    verticalArrangement = Arrangement.spacedBy(Spacing.m)
                ) {
                    Conversions(busy)
                    Starts()
                    Library(busy)
                }
            }
        }
    }

    @Composable
    private fun Conversions(busy: Boolean) {
        val results by SpeedTest.results.collectAsStateWithLifecycle()
        SectionTitle(stringResource(R.string.speed_conversions))
        Line(stringResource(R.string.speed_conversions_body))
        MainButton(
            stringResource(R.string.speed_start),
            onClick = { SpeedTest.start(this, SpeedTest::runAll) },
            modifier = Modifier.fillMaxWidth(),
            enabled = !busy
        )
        for (result in results) {
            val name = stringResource(result.test.label)
            when {
                !result.isDone -> Line(stringResource(R.string.speed_running, name))

                result.problem != null -> Line(stringResource(R.string.speed_failed, name, result.problem))

                else -> Line(
                    stringResource(R.string.speed_time, name, time(result.millis), time(result.test.goalMillis))
                )
            }
        }
    }

    @Composable
    private fun Starts() {
        val times by SpeedMeter.times.collectAsStateWithLifecycle()
        SectionTitle(stringResource(R.string.speed_starts))
        Line(stringResource(R.string.speed_starts_body))
        times[SpeedMeter.COLD_START]?.let {
            Line(stringResource(R.string.speed_time, stringResource(R.string.speed_cold), time(it), time(COLD_GOAL)))
        }
        times[SpeedMeter.SHARE_COLD]?.let {
            Line(stringResource(R.string.speed_share_cold, time(it)))
        }
        times[SpeedMeter.SHARE_WARM]?.let {
            Line(stringResource(R.string.speed_time, stringResource(R.string.speed_share), time(it), time(SHARE_GOAL)))
        }
    }

    @Composable
    private fun Library(busy: Boolean) {
        val frames by SpeedMeter.frames.collectAsStateWithLifecycle()
        val format = rememberValueFormatter()
        SectionTitle(stringResource(R.string.speed_library))
        Line(stringResource(R.string.speed_library_body))
        QuietButton(stringResource(R.string.speed_fill), {
            SpeedMeter.forgetFrames()
            SpeedTest.start(this) { it.fillLibrary() }
        })
        QuietButton(stringResource(R.string.speed_empty), {
            SpeedTest.start(this) { it.emptyLibrary() }
        })
        if (busy) Line(stringResource(R.string.speed_busy))
        if (frames.all > 0) {
            Line(
                stringResource(
                    R.string.speed_frames,
                    format.count(frames.late),
                    format.count(frames.all),
                    time(frames.worstMillis)
                )
            )
        }
    }

    @Composable
    private fun time(millis: Long) =
        stringResource(R.string.speed_milliseconds, rememberValueFormatter().count(millis.toInt()))

    @Composable
    private fun Line(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium)

    private companion object {
        const val COLD_GOAL = 800L
        const val SHARE_GOAL = 500L
    }
}

private val SpeedTest.Test.label: Int
    @StringRes get() = when (this) {
        SpeedTest.Test.Photo -> R.string.speed_photo
        SpeedTest.Test.Video -> R.string.speed_video
        SpeedTest.Test.Container -> R.string.speed_container
    }
