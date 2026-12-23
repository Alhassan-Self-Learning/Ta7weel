package com.ta7weel.feature.convert

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import com.ta7weel.core.designsystem.theme.Ta7weelTheme
import com.ta7weel.core.files.InputFile
import com.ta7weel.core.model.FileFormat
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.Estimate
import com.ta7weel.engine.api.MediaInfo
import com.ta7weel.engine.api.Trim
import com.ta7weel.engine.api.Turn
import com.ta7weel.engine.api.VideoCodec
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
            Sheet(listOf(file("letter.docx", FileFormat.Docx)), Choices.Unsupported(listOf(FileFormat.Docx)))
        }),
        UnsupportedPicture("convert_unsupported_picture", content = {
            Sheet(listOf(file("scan.tiff", FileFormat.Tiff)), Choices.Unsupported(listOf(FileFormat.Tiff)))
        }),
        Video("convert_video", content = { Sheet(listOf(video), aVideo()) }),
        Videos("convert_videos", content = {
            Sheet(
                List(2) { video },
                aVideo(ConversionOptions(shortestSide = 720))
                    .copy(media = null, estimate = Estimate(3_100_000, losesQuality = true))
            )
        }),
        VideoMore("convert_video_more", WindowSize.Component, {
            Sheet(listOf(video), aVideo(allForVideo).copy(hdr = true, estimate = Estimate(15_200_000, true)))
        }),
        Cutting("convert_cutting", WindowSize.Component, {
            Sheet(listOf(video), aVideo(ConversionOptions(trim = Trim(12_300, 65_000))), playback = { FakePlayback() })
        }),
        CuttingUnplayable("convert_cutting_unplayable", WindowSize.Component, {
            Sheet(listOf(sound), aSound(ConversionOptions(trim = Trim(0, 20_000))), playback = { FakePlayback(true) })
        }),
        SoundOfVideo("convert_sound_of_video", content = {
            Sheet(listOf(video), aVideo(target = FileFormat.M4a).copy(estimate = Estimate(1_400_000, false)))
        }),
        Sound("convert_sound", content = { Sheet(listOf(sound), aSound()) }),
        UnsupportedVideo("convert_unsupported_video", content = {
            Sheet(listOf(file("clip.avi", FileFormat.Avi)), Choices.Unsupported(listOf(FileFormat.Avi)))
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
private fun Sheet(
    files: List<InputFile>,
    choices: Choices,
    note: String? = null,
    playback: @Composable () -> Playback = { FakePlayback() }
) = ConvertSheet(rememberFiles(files, note), choices, ConvertActions(), playback = playback)

/** Shows a grey area where the video would be. */
private class FakePlayback(override val failed: Boolean = false) : Playback {
    override val positionMs = 12_300L
    override val isPlaying = false
    override fun play(untilMs: Long) = Unit
    override fun pause() = Unit
    override fun seek(positionMs: Long) = Unit

    @Composable
    override fun Picture(modifier: Modifier) = Box(modifier.fillMaxSize().background(Color.DarkGray))
}

private val video = file("VID_20260715.mov", FileFormat.Mov)
private val sound = file("voice.opus", FileFormat.Opus)
private val allForVideo = ConversionOptions(
    shortestSide = 720,
    maxBytes = 16_000_000,
    videoCodec = VideoCodec.Hevc,
    mute = true,
    keepHdr = true,
    keepLocation = true
)

private fun aVideo(options: ConversionOptions = ConversionOptions(), target: FileFormat = FileFormat.Mp4) =
    Choices.Ready(
        targets = listOf(FileFormat.Mp4, FileFormat.M4a, FileFormat.Wav),
        selection = Selection(target, options),
        sources = listOf(FileFormat.Mov),
        media = MediaInfo(1920, 1080, durationMs = 95_400, canTrim = true, hasSound = true),
        videoCodecs = VideoCodec.entries,
        estimate = Estimate(4_730_000, losesQuality = false)
    )

private fun aSound(options: ConversionOptions = ConversionOptions()) = Choices.Ready(
    targets = listOf(FileFormat.M4a, FileFormat.Wav),
    selection = Selection(FileFormat.M4a, options),
    sources = listOf(FileFormat.Opus),
    media = MediaInfo(0, 0, durationMs = 48_200, canTrim = true, hasSound = true),
    estimate = Estimate(1_160_000, losesQuality = true)
)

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
