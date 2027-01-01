package com.ta7weel.feature.convert

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.ta7weel.core.designsystem.theme.Ta7weelTheme
import com.ta7weel.core.files.InputFile
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.Estimate
import com.ta7weel.engine.api.Kept
import com.ta7weel.engine.api.MediaInfo
import com.ta7weel.engine.api.PagePick
import com.ta7weel.engine.api.Quality
import com.ta7weel.engine.api.Trim
import com.ta7weel.engine.api.Turn
import com.ta7weel.engine.api.VideoCodec
import com.ta7weel.testing.ScreenVariant
import com.ta7weel.testing.VariantRule
import com.ta7weel.testing.WindowSize
import com.ta7weel.testing.assertAccessible
import com.ta7weel.testing.assertLooksLike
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
        VideoToGif("convert_video_gif", content = {
            Sheet(listOf(video), aVideo(target = FileFormat.Gif).copy(estimate = null))
        }),
        PhotosToMoving("convert_photos_moving", content = {
            Sheet(photos, photosToMoving(FileFormat.WebP))
        }),
        PhotosToGif("convert_photos_gif", content = { Sheet(photos, photosToMoving(FileFormat.Gif)) }),
        Song("convert_song", WindowSize.Component, {
            Sheet(listOf(song), aSound(ConversionOptions(quality = Quality.Small)).copy(kept = songsKeep))
        }),
        SongToOgg("convert_song_ogg", WindowSize.Component, {
            Sheet(
                listOf(song),
                aSound(ConversionOptions(quality = Quality.Small), FileFormat.Ogg).copy(kept = songsKeep)
            )
        }),
        Sound("convert_sound", content = { Sheet(listOf(sound), aSound()) }),
        UnsupportedVideo("convert_unsupported_video", content = {
            Sheet(listOf(file("clip.avi", FileFormat.Avi)), Choices.Unsupported(listOf(FileFormat.Avi)))
        }),
        Mixed("convert_mixed", content = { Sheet(photos, Choices.Mixed) }),
        PhotosToPdf("convert_pdf_photos", WindowSize.Component, { Sheet(photos, photosToPdf) }),
        Merge("convert_pdf_merge", content = { Sheet(pdfs, merge) }),
        PdfToPictures("convert_pdf_pictures", content = { Sheet(pdfs.take(1), pdfToPictures) }),
        TextToPdf("convert_pdf_text", content = { Sheet(listOf(file("ملاحظات.txt", FileFormat.Txt)), textToPdf) }),
        OfficeToPdf("convert_office_pdf", content = {
            Sheet(listOf(file("تقرير الميناء.docx", FileFormat.Docx)), officeToPdf)
        }),
        OfficeText("convert_office_text", content = {
            Sheet(listOf(file("تقرير الميناء.docx", FileFormat.Docx)), officeText)
        }),
        OfficeTable("convert_office_table", content = {
            Sheet(listOf(file("Sales 2026.xlsx", FileFormat.Xlsx)), officeTable)
        }),
        Locked("convert_pdf_locked", content = { Sheet(pdfs, pdfChoices(locked(wrong = false))) }),
        WrongPassword("convert_pdf_wrong", content = { Sheet(pdfs, pdfChoices(locked(wrong = true))) }),
        Restricted("convert_pdf_restricted", content = {
            Sheet(pdfs.take(1), pdfChoices(DocumentState(sources(1)).with(0, FileState.Open(9, mayChange = false))))
        }),
        Opening("convert_pdf_opening", content = { Sheet(pdfs, pdfChoices(DocumentState(sources(2)))) }),
        Damaged("convert_pdf_damaged", content = {
            Sheet(pdfs.take(1), pdfChoices(DocumentState(sources(1)).with(0, FileState.Failed(ErrorCode.DamagedFile))))
        }),
        Arrange("convert_pages", content = { Pages(arranged) }),
        ArrangeNothing("convert_pages_first", content = { Pages(PageList.of(List(7) { PagePick(0, it) })) })
    }

    @get:Rule(order = 0)
    val setUp = VariantRule(variant, case.window)

    @get:Rule(order = 1)
    val compose = createComposeRule()

    @Test
    fun looksRightAndIsAccessible() {
        compose.setContent { Ta7weelTheme { Surface { case.content() } } }
        compose.assertLooksLike("${case.fileName}_${variant.suffix}")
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
    onBrowse = {},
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
internal class FakePlayback(override val failed: Boolean = false) : Playback {
    override val positionMs = 12_300L
    override val isPlaying = false
    override fun play(untilMs: Long) = Unit
    override fun pause() = Unit
    override fun seek(positionMs: Long) = Unit

    @Composable
    override fun Picture(modifier: Modifier) = Box(modifier.fillMaxSize().background(ComposeColor.DarkGray))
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
        targets = listOf(
            FileFormat.Mp4,
            FileFormat.Mp3,
            FileFormat.M4a,
            FileFormat.Gif,
            FileFormat.WebP,
            FileFormat.Wav,
            FileFormat.Flac,
            FileFormat.Opus,
            FileFormat.Ogg
        ),
        selection = Selection(target, options),
        sources = listOf(FileFormat.Mov),
        media = MediaInfo(1920, 1080, durationMs = 95_400, canTrim = true, hasSound = true),
        videoCodecs = VideoCodec.entries,
        estimate = Estimate(4_730_000, losesQuality = false)
    )

private val song = file("أغنية.flac", FileFormat.Flac)
private val songsKeep = mapOf(FileFormat.Mp3 to Kept.TitleAndCover, FileFormat.Ogg to Kept.Title)

private fun photosToMoving(target: FileFormat) =
    ready(target = target, options = ConversionOptions(moving = true)).copy(
        targets = listOf(FileFormat.Jpeg, FileFormat.WebP, FileFormat.Png, FileFormat.Gif, FileFormat.Pdf),
        files = photos.size,
        canMove = true
    )

private fun aSound(options: ConversionOptions = ConversionOptions(), target: FileFormat = FileFormat.Mp3) =
    Choices.Ready(
        targets = listOf(
            FileFormat.Mp3,
            FileFormat.M4a,
            FileFormat.Wav,
            FileFormat.Flac,
            FileFormat.Opus,
            FileFormat.Ogg
        ),
        selection = Selection(target, options),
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

private val photos = List(3) { file("IMG_$it.HEIC", FileFormat.Heic) }

private val pdfs = listOf(file("Contract.pdf", FileFormat.Pdf), file("العقد الجديد.pdf", FileFormat.Pdf))

private fun sources(count: Int) = pdfs.take(count).map { SourceFile(it.name, FileFormat.Pdf) }

private fun pdfChoices(document: DocumentState, target: FileFormat = FileFormat.Pdf) = Choices.Ready(
    targets = listOf(FileFormat.Jpeg, FileFormat.Png, FileFormat.Txt, FileFormat.Pdf),
    selection = Selection(target, ConversionOptions()),
    sources = listOf(FileFormat.Pdf),
    document = document
)

private fun locked(wrong: Boolean) =
    DocumentState(sources(2)).with(0, FileState.Open(3)).with(1, FileState.Locked(wrong))

/** One had a password, and one is damaged. */
private val merge = pdfChoices(
    DocumentState(sources(2) + SourceFile("Annex.pdf", FileFormat.Pdf))
        .with(0, FileState.Open(3))
        .with(1, FileState.Open(9, hadPassword = true))
        .with(2, FileState.Failed(ErrorCode.DamagedFile))
)
private val pdfToPictures = pdfChoices(DocumentState(sources(1)).with(0, FileState.Open(12)), FileFormat.Jpeg)
    .let { ready -> ready.copy(document = ready.document?.run { copy(pages = pages.toggle(3).removeSelected()) }) }
private val photosToPdf = ready(target = FileFormat.Pdf).copy(
    targets = listOf(FileFormat.Jpeg, FileFormat.WebP, FileFormat.Pdf),
    document = photos.foldIndexed(DocumentState(photos.map { SourceFile(it.name, FileFormat.Heic) })) { index, all, _ ->
        all.with(index, FileState.Open(1))
    }
)
private val textToPdf = Choices.Ready(
    targets = listOf(FileFormat.Pdf),
    selection = Selection(FileFormat.Pdf, ConversionOptions()),
    sources = listOf(FileFormat.Txt)
)
private val officeToPdf = Choices.Ready(
    targets = listOf(FileFormat.Pdf, FileFormat.Txt, FileFormat.Html),
    selection = Selection(FileFormat.Pdf, ConversionOptions()),
    sources = listOf(FileFormat.Docx)
)
private val officeText = officeToPdf.copy(selection = Selection(FileFormat.Txt, ConversionOptions()))
private val officeTable = Choices.Ready(
    targets = listOf(FileFormat.Pdf, FileFormat.Csv),
    selection = Selection(FileFormat.Csv, ConversionOptions()),
    sources = listOf(FileFormat.Xlsx)
)
private val arranged = PageList.of(List(7) { PagePick(0, it) })
    .toggle(4).startFileAtSelected().selectAll(false)
    .toggle(1).turnSelected().toggle(5).move(6, 0)

@Composable
private fun Pages(pages: PageList) =
    ArrangePages(pages, canStartFiles = true, onChange = {}, picture = ::page, onDone = {})

/** A page with a heading and some lines, each one a little different. */
@Suppress("RedundantSuspendModifier")
private suspend fun page(pick: PagePick, width: Int): Bitmap {
    val page = Bitmap.createBitmap(width, width * 842 / 595, Bitmap.Config.ARGB_8888)
    page.eraseColor(Color.WHITE)
    val canvas = Canvas(page).apply { scale(width / 100f, width / 100f) }
    val ink = Paint().apply { color = Color.rgb(0x33, 0x55, 0x66 + pick.page * 16) }
    canvas.drawRect(12f, 12f, 40f + pick.page * 6, 20f, ink)
    repeat(4 + pick.page) { line -> canvas.drawRect(12f, 30f + line * 10, 88f - line * 7 % 30, 33f + line * 10, ink) }
    return page
}

/** The text comes from :feature:intake, which this module cannot see. */
@Composable
private fun leftOut() = when (LocalConfiguration.current.locales[0].language) {
    "ar" -> "استُبعد ملفان لأن تحويل لا يستطيع فتحهما أو استخدامهما."
    else -> "2 files are left out, because Ta7weel cannot open or use them."
}

private fun file(name: String, format: FileFormat) =
    InputFile(Uri.EMPTY, name, 4_733_000, format) { error("Nothing is read here") }
