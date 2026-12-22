package com.ta7weel.feature.convert

import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import com.ta7weel.core.designsystem.theme.Ta7weelTheme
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
class ConvertScreenshotTest(private val case: Case, private val variant: ScreenVariant) {
    enum class Case(val fileName: String, val content: @Composable () -> Unit) {
        Ready("convert", { Screen(ConvertSamples.ready()) }),
        Offline("convert_offline", { Screen(ConvertSamples.ready(), offline = true) }),
        Empty("convert_empty", { Screen(ConvertUiState.Ready(emptyList())) }),
        Loading("convert_loading", { Screen(ConvertUiState.Loading) }),
        Failed("convert_error", { Screen(ConvertUiState.Failed) }),
        Options("convert_options", { ConvertOptions(ConvertSamples.options(), onConvert = {}) })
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
private fun Screen(state: ConvertUiState, offline: Boolean = false) =
    ConvertScreen(state, offline, onChooseFiles = {}, onPaste = {}, onPreset = {}, onRetry = {})
