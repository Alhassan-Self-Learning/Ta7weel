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
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.Turn
import com.ta7weel.testing.ScreenVariant
import com.ta7weel.testing.VariantRule
import com.ta7weel.testing.WindowSize
import com.ta7weel.testing.assertAccessible
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

/** Draws the screen in each of its states and variants, and checks that each one is accessible. */
@RunWith(ParameterizedRobolectricTestRunner::class)
class ConvertScreenshotTest(private val case: Case, private val variant: ScreenVariant) {
    enum class Case(
        val fileName: String,
        val window: WindowSize = WindowSize.Phone,
        val content: @Composable () -> Unit
    ) {
        Ready("convert", content = { Screen(presets()) }),
        Offline("convert_offline", content = { Screen(presets(), offline = true) }),
        Empty("convert_empty", content = { Screen(ConvertUiState.Ready(emptyList())) }),
        Loading("convert_loading", content = { Screen(ConvertUiState.Loading) }),
        Failed("convert_error", content = { Screen(ConvertUiState.Failed) }),
        Photos("convert_options", content = { Sheet(photos, ready()) }),
        OneFile("convert_options_one", content = {
            Sheet(
                listOf(file("صورة من الرحلة.png", FileFormat.Png)),
                ready(target = FileFormat.Jpeg, sources = listOf(FileFormat.Png))
            )
        }),
        LeftOut("convert_options_left_out", content = {
            Sheet(listOf(file("a.gif", FileFormat.Gif), file("b.webp", FileFormat.WebP)), moving, leftOut())
        }),
        Checking("convert_checking", content = { Sheet(photos, Choices.Loading) }),
        More("convert_more", WindowSize.Component, { Sheet(photos, ready(options = everything)) }),
        OwnPreset("convert_own_preset", WindowSize.Component, { Sheet(photos, ready(options = kept, preset = own())) }),
        Unsupported("convert_unsupported", content = {
            Sheet(listOf(file("clip.mp4", FileFormat.Mp4)), Choices.Unsupported(listOf(FileFormat.Mp4)))
        }),
        UnsupportedPicture("convert_unsupported_picture", content = {
            Sheet(listOf(file("scan.tiff", FileFormat.Tiff)), Choices.Unsupported(listOf(FileFormat.Tiff)))
        }),
        Mixed("convert_mixed", content = { Sheet(photos, Choices.Mixed) })
    }

    @get:Rule(order = 0)
    val setUp = VariantRule(variant, case.window)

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
private fun presets() = ConvertUiState.Ready((listOf(own()) + PresetStore.builtIn).map { it.toUi() })

@Composable
private fun Sheet(files: List<InputFile>, choices: Choices, note: String? = null) =
    ConvertSheet(rememberFiles(files, note), choices, ConvertActions())

@Composable
private fun own() = Preset(
    "own",
    if (LocalConfiguration.current.locales[0].language == "ar") "صور المدونة" else "Blog pictures",
    null,
    Selection(FileFormat.WebP, kept)
)

private val kept = ConversionOptions(longestSide = 1200, keepDetails = true)
private val everything = ConversionOptions(
    longestSide = 1600,
    maxBytes = 500_000,
    turn = Turn.Right,
    keepLocation = true,
    keepDetails = true
)

private fun ready(
    options: ConversionOptions = ConversionOptions(),
    target: FileFormat = FileFormat.Jpeg,
    sources: List<FileFormat> = listOf(FileFormat.Heic),
    preset: Preset? = null
) = Choices.Ready(
    targets = listOf(FileFormat.Jpeg, FileFormat.WebP, FileFormat.Png, FileFormat.Heic, FileFormat.Avif),
    selection = Selection(preset?.selection?.target ?: target, options),
    sources = sources,
    preset = preset
)

private val moving = ready(sources = listOf(FileFormat.Gif, FileFormat.WebP)).copy(moving = true)

/** The text comes from :feature:intake, which this module cannot see. */
@Composable
private fun leftOut() = when (LocalConfiguration.current.locales[0].language) {
    "ar" -> "استُبعد ملفان لأن تحويل لا يستطيع فتحهما أو استخدامهما."
    else -> "2 files are left out, because Ta7weel cannot open or use them."
}

private val photos = List(3) { file("IMG_$it.HEIC", FileFormat.Heic) }

private fun file(name: String, format: FileFormat) =
    InputFile(Uri.EMPTY, name, 4_733_000, format) { error("Nothing is read here") }
