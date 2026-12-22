package com.ta7weel.feature.convert

import android.net.Uri
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import com.ta7weel.core.designsystem.theme.Ta7weelTheme
import com.ta7weel.core.files.InputFile
import com.ta7weel.core.model.FileFormat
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
        Photos("convert_options", { Options(photos) }),
        OneFile("convert_options_one", { Options(listOf(file("تقرير المشروع النهائي.docx", FileFormat.Docx))) }),
        LeftOut(
            "convert_options_left_out",
            { Options(listOf(file("a.mp4", FileFormat.Mp4), file("b.mkv", FileFormat.Mkv)), leftOut()) }
        ),
        Mixed("convert_mixed", { MixedFiles(onClose = {}) })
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
private fun Screen(state: ConvertUiState, offline: Boolean = false) = ConvertScreen(
    state,
    offline,
    onChooseFiles = {},
    onChoosePhotos = {},
    onLink = {},
    onPreset = {},
    onRetry = {}
)

@Composable
private fun Options(files: List<InputFile>, note: String? = null) =
    ConvertOptions(rememberConvertOptions(files, note), onConvert = { _, _ -> })

/** The text comes from :feature:intake, which this module cannot see. */
@Composable
private fun leftOut() = when (LocalConfiguration.current.locales[0].language) {
    "ar" -> "استُبعد ملفان لأن تحويل لا يستطيع فتحهما أو استخدامهما."
    else -> "2 files are left out, because Ta7weel cannot open or use them."
}

private val photos = List(3) { file("IMG_$it.HEIC", FileFormat.Heic) }

private fun file(name: String, format: FileFormat) =
    InputFile(Uri.EMPTY, name, 4_733_000, format) { error("Nothing is read here") }
