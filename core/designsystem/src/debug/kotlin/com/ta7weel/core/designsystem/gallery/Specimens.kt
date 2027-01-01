package com.ta7weel.core.designsystem.gallery

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.res.stringResource
import com.ta7weel.core.designsystem.R
import com.ta7weel.core.designsystem.component.CapsuleSize
import com.ta7weel.core.designsystem.component.ConversionProgress
import com.ta7weel.core.designsystem.component.DialogButton
import com.ta7weel.core.designsystem.component.EmptyState
import com.ta7weel.core.designsystem.component.ErrorState
import com.ta7weel.core.designsystem.component.Fact
import com.ta7weel.core.designsystem.component.FactList
import com.ta7weel.core.designsystem.component.FileKind
import com.ta7weel.core.designsystem.component.FileTile
import com.ta7weel.core.designsystem.component.FormatCapsule
import com.ta7weel.core.designsystem.component.JobRow
import com.ta7weel.core.designsystem.component.JobRowStatus
import com.ta7weel.core.designsystem.component.LoadingState
import com.ta7weel.core.designsystem.component.MainButton
import com.ta7weel.core.designsystem.component.MoreMenu
import com.ta7weel.core.designsystem.component.Notice
import com.ta7weel.core.designsystem.component.OptionChip
import com.ta7weel.core.designsystem.component.PickRow
import com.ta7weel.core.designsystem.component.QuietButton
import com.ta7weel.core.designsystem.component.RowAction
import com.ta7weel.core.designsystem.component.SearchField
import com.ta7weel.core.designsystem.component.SheetLayout
import com.ta7weel.core.designsystem.component.SourcePanel
import com.ta7weel.core.designsystem.component.StepList
import com.ta7weel.core.designsystem.component.SwitchRow
import com.ta7weel.core.designsystem.format.rememberValueFormatter
import com.ta7weel.core.designsystem.theme.Spacing

/** One component in all its states. [name] is its name in the code, and the name of its screenshots. */
class Specimen(val name: String, val content: @Composable () -> Unit) {
    override fun toString(): String = name
}

/** Every component. The gallery shows this list and the screenshot tests go through it, so neither can miss one. */
val specimens: List<Specimen> = listOf(
    Specimen("FormatCapsule") { CapsuleSpecimen() },
    Specimen("ConversionProgress") { ProgressSpecimen() },
    Specimen("SourcePanel") {
        SourcePanel(
            stringResource(R.string.ds_sample_choose),
            stringResource(R.string.ds_sample_choose_body),
            R.drawable.ic_add_file,
            onClick = {}
        )
    },
    Specimen("JobRow") { JobRowSpecimen() },
    Specimen("FileTile") { FileTileSpecimen() },
    Specimen("OptionChip") { OptionChipSpecimen() },
    Specimen("PickRow") { PickRowSpecimen() },
    Specimen("StepList") {
        StepList(listOf(stringResource(R.string.ds_sample_step_one), stringResource(R.string.ds_sample_step_two)))
    },
    Specimen("SwitchRow") {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            listOf(true, false).forEach { on ->
                SwitchRow(
                    stringResource(
                        R.string.ds_sample_switch
                    ),
                    stringResource(R.string.ds_sample_switch_body),
                    on,
                    {
                    }
                )
            }
        }
    },
    Specimen("SearchField") {
        SearchField(
            text = "IMG_20",
            label = stringResource(R.string.ds_sample_search),
            closeLabel = stringResource(R.string.ds_sample_cancel),
            onChange = {}
        )
    },
    Specimen("MoreMenu") {
        MoreMenu(stringResource(R.string.ds_sample_more)) {
            Title(stringResource(R.string.ds_sample_fact_size))
            Choice(stringResource(R.string.ds_sample_high_quality), isChosen = true, onClick = {})
            Item(stringResource(R.string.ds_sample_share), onClick = {}, icon = R.drawable.ic_share)
        }
    },
    Specimen("BottomSheet") { SheetSpecimen() },
    Specimen("EmptyState") {
        EmptyState(
            stringResource(R.string.ds_sample_empty_title),
            stringResource(R.string.ds_sample_empty_body),
            actionLabel = stringResource(R.string.ds_sample_choose)
        )
    },
    Specimen("ErrorState") {
        ErrorState(
            stringResource(R.string.ds_sample_error_title),
            stringResource(R.string.ds_sample_error_body),
            actionLabel = stringResource(R.string.ds_sample_retry)
        )
    },
    Specimen("LoadingState") { LoadingState() },
    Specimen("Notice") {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
            Notice(stringResource(R.string.ds_sample_offline), R.drawable.ic_offline)
            Notice(
                stringResource(R.string.ds_sample_offline),
                R.drawable.ic_offline,
                actions = listOf(
                    RowAction(stringResource(R.string.ds_sample_use_data)) {},
                    RowAction(stringResource(R.string.ds_sample_retry)) {}
                )
            )
        }
    },
    Specimen("FactList") {
        FactList(
            listOf(
                Fact(stringResource(R.string.ds_sample_fact_size), rememberValueFormatter().fileSize(4_700_000)),
                Fact(stringResource(R.string.ds_sample_fact_folder), "Pictures/Ta7weel")
            )
        )
    },
    Specimen("Buttons") { ButtonsSpecimen() },
    Specimen("Typography") { TypographySpecimen() }
)

@Composable
private fun CapsuleSpecimen() {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.l)) {
        FormatCapsule("HEIC", "JPEG", size = CapsuleSize.Large)
        FormatCapsule("HEIC", "JPEG", size = CapsuleSize.Large, done = true)
        FormatCapsule("MKV", "MP4")
        FormatCapsule("MKV", "MP4", done = true)
        FormatCapsule(stringResource(R.string.ds_sample_link), "MP3")
    }
}

@Composable
private fun ProgressSpecimen() {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.l)) {
        listOf(0, 4, 62, 100).forEach { ConversionProgress(it) }
        ConversionProgress(percent = null)
    }
}

@Composable
private fun JobRowSpecimen() {
    val format = rememberValueFormatter()
    val lecture = stringResource(R.string.ds_sample_lecture)
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        val cancel = RowAction(stringResource(R.string.ds_sample_cancel), R.drawable.ic_close) {}
        JobRow(
            title = lecture,
            source = "MKV",
            target = "MP4",
            status = JobRowStatus.Running(62, stringResource(R.string.ds_sample_time_left)),
            onClick = {},
            action = cancel
        )
        JobRow(
            title = "podcast-2026-12-20-the-very-long-original-file-name.wav",
            source = "WAV",
            target = "FLAC",
            status = JobRowStatus.Running(null, stringResource(R.string.ds_sample_reading)),
            onClick = {},
            action = cancel
        )
        JobRow(
            title = "episode-12.mp3",
            source = stringResource(R.string.ds_sample_link),
            target = "MP3",
            status = JobRowStatus.Waiting(stringResource(R.string.ds_sample_waiting)),
            onClick = {},
            action = RowAction(stringResource(R.string.ds_sample_use_data)) {}
        )
        JobRow(
            title = "archive.webm",
            source = "WebM",
            target = "MP4",
            status = JobRowStatus.Paused(40, stringResource(R.string.ds_sample_paused)),
            onClick = {},
            action = RowAction(stringResource(R.string.ds_sample_resume), R.drawable.ic_resume) {}
        )
        JobRow(
            title = "IMG_2041.HEIC",
            source = "HEIC",
            target = "JPEG",
            status = JobRowStatus.Done(stringResource(R.string.ds_sample_smaller, format.percent(71))),
            onClick = {},
            action = RowAction(stringResource(R.string.ds_sample_share), R.drawable.ic_share) {}
        )
        JobRow(
            title = "scan.tiff",
            source = "TIFF",
            target = "PDF",
            status = JobRowStatus.Failed(stringResource(R.string.ds_sample_error_title)),
            onClick = {},
            action = RowAction(stringResource(R.string.ds_sample_retry)) {}
        )
        JobRow(
            title = "clip.mov",
            source = "MOV",
            target = "GIF",
            status = JobRowStatus.Cancelled(stringResource(R.string.ds_sample_cancelled)),
            onClick = {},
            selected = true
        )
        listOf(true, false).forEach { ticked ->
            JobRow(
                title = "IMG_2041.HEIC",
                source = "HEIC",
                target = "JPEG",
                status = JobRowStatus.Done(stringResource(R.string.ds_sample_smaller, format.percent(71))),
                onClick = {},
                ticked = ticked,
                onLongClick = {}
            )
        }
    }
}

/** Stands for what Android draws from a photo. */
private val samplePicture: ImageBitmap by lazy {
    ImageBitmap(64, 64).also {
        val paint = Paint().apply { shader = LinearGradientShader(Offset.Zero, Offset(64f, 64f), sunset) }
        Canvas(it).drawRect(0f, 0f, 64f, 64f, paint)
    }
}
private val sunset = listOf(Color(0xFF9CC4E4), Color(0xFFB5763F))

@Composable
private fun FileTileSpecimen() {
    val format = rememberValueFormatter()
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            FileTile("IMG_2041.jpg", "JPEG", format.fileSize(1_840_000), FileKind.Image, {}, Modifier.weight(1f))
            FileTile(
                name = stringResource(R.string.ds_sample_contract),
                format = "PDF",
                detail = format.fileSize(412_000),
                kind = FileKind.Document,
                onClick = {},
                modifier = Modifier.weight(1f),
                selected = true
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            FileTile("trip-final-export.mp4", "MP4", format.fileSize(1_260_000_000), FileKind.Video, {
            }, Modifier.weight(1f))
            FileTile(
                name = "voice.mp3",
                format = "MP3",
                detail = format.fileSize(930_000),
                kind = FileKind.Audio,
                onClick = {},
                modifier = Modifier.weight(1f),
                missing = stringResource(R.string.ds_sample_missing)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            listOf(true, false).forEach { ticked ->
                FileTile(
                    name = "IMG_2041.jpg",
                    format = "JPEG",
                    detail = format.fileSize(1_840_000),
                    kind = FileKind.Image,
                    onClick = {},
                    modifier = Modifier.weight(1f),
                    picture = samplePicture,
                    ticked = ticked,
                    onLongClick = {}
                )
            }
        }
    }
}

@Composable
private fun OptionChipSpecimen() {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        verticalArrangement = Arrangement.spacedBy(Spacing.s)
    ) {
        listOf("JPEG", "PNG", "WebP", "AVIF").forEachIndexed { index, label ->
            OptionChip(label, selected = index == 0, onClick = {})
        }
        OptionChip(stringResource(R.string.ds_sample_high_quality), selected = false, onClick = {})
    }
}

@Composable
private fun PickRowSpecimen() {
    val format = rememberValueFormatter()
    // Two colours are enough to show where a picture goes and how it is cut.
    val picture = remember {
        ImageBitmap(4, 2).also {
            val canvas = Canvas(it)
            canvas.drawRect(Rect(0f, 0f, 4f, 2f), Paint().apply { color = Color(0xFF146C5C) })
            canvas.drawRect(Rect(1f, 0f, 2f, 1f), Paint().apply { color = Color(0xFFF0BE5A) })
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        PickRow(
            title = stringResource(R.string.ds_sample_alt),
            detail = "JPEG",
            kind = FileKind.Image,
            picked = true,
            onPick = {},
            preview = picture
        )
        PickRow(
            title = "trip-final-export.mp4",
            detail = "\u2068MP4\u2069 · \u2068${format.fileSize(1_260_000_000)}\u2069",
            kind = FileKind.Video,
            picked = false,
            onPick = {}
        )
        listOf(true, false).forEach {
            PickRow(if (it) "1080p" else "720p", "MP4", FileKind.Video, picked = it, onPick = {}, onlyOne = true)
        }
    }
}

/** The inside of the bottom sheet. The app's own screenshots show it sliding over a screen. */
@Composable
private fun SheetSpecimen() {
    SheetLayout(
        title = "IMG_2041.HEIC",
        supporting = rememberValueFormatter().fileSize(4_700_000),
        modifier = Modifier.padding(top = Spacing.l),
        action = { MainButton(stringResource(R.string.ds_sample_convert), {}, Modifier.fillMaxWidth()) }
    ) {
        FormatCapsule("HEIC", "JPEG", size = CapsuleSize.Large)
        OptionChipSpecimen()
    }
}

@Composable
private fun ButtonsSpecimen() {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
        MainButton(stringResource(R.string.ds_sample_convert), {}, Modifier.fillMaxWidth())
        MainButton(stringResource(R.string.ds_sample_convert), {}, Modifier.fillMaxWidth(), enabled = false)
        QuietButton(stringResource(R.string.ds_sample_share), {}, icon = R.drawable.ic_share)
        QuietButton(stringResource(R.string.ds_sample_retry), {})
        DialogButton(stringResource(R.string.ds_sample_retry), {})
        DialogButton(stringResource(R.string.ds_sample_retry), {}, enabled = false)
    }
}

@Composable
private fun TypographySpecimen() {
    val text = stringResource(R.string.ds_sample_type)
    val type = MaterialTheme.typography
    Surface(color = MaterialTheme.colorScheme.background) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            listOf(type.headlineLarge, type.headlineSmall, type.titleLarge, type.titleMedium, type.bodyLarge)
                .forEach { Text(text, style = it) }
            Text("0123456789\n1111111111", style = type.bodyLarge)
            Text(text, style = type.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(text, style = type.labelSmall)
        }
    }
}
