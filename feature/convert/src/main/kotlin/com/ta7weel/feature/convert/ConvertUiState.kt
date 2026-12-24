package com.ta7weel.feature.convert

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.MediaKind
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.Estimate
import com.ta7weel.engine.api.Kept
import com.ta7weel.engine.api.MediaInfo
import com.ta7weel.engine.api.VideoCodec

/** The presets on the home screen. */
@Immutable
sealed interface ConvertUiState {
    data object Loading : ConvertUiState

    /** The saved presets could not be read. Choosing files still works. */
    data object Failed : ConvertUiState

    data class Ready(val presets: List<PresetUi>) : ConvertUiState
}

@Immutable
data class PresetUi(val id: String, val name: String, val source: String, val target: String)

/** The chosen files in words. */
@Immutable
internal data class FilesUi(
    val title: String,
    val supporting: String,
    val source: String,
    /** Something to know about these files, such as that some are left out. */
    val note: String? = null
)

/** What the chosen files can become. */
@Immutable
internal sealed interface Choices {
    /** The phone is being checked, which takes a moment after an installation or an update of Android. */
    data object Loading : Choices

    /** Nothing suits all of the files. */
    data object Mixed : Choices

    /** Nothing in this version, or on this phone, reads [formats]. */
    data class Unsupported(val formats: List<FileFormat>) : Choices

    data class Ready(
        val targets: List<FileFormat>,
        val selection: Selection,
        /** What the files are now. */
        val sources: List<FileFormat>,
        /** The one that [selection] came from, for as long as nothing was changed. */
        val preset: Preset? = null,
        /** At least one file moves, and the result will not. */
        val moving: Boolean = false,
        /** What is in the video or sound. Null when there are several, or it is something else. */
        val media: MediaInfo? = null,
        /** At least one video has HDR. */
        val hdr: Boolean = false,
        /** What this phone can store a video as. */
        val videoCodecs: List<VideoCodec> = emptyList(),
        /** For all files together. Null until it is known, and when nobody can say. */
        val estimate: Estimate? = null,
        /** Only for files that have pages or can become pages of one file. */
        val document: DocumentState? = null,
        /** How many files were chosen. */
        val files: Int = 1,
        /** These pictures can become one that moves. */
        val canMove: Boolean = false,
        /** What each target leaves of the title and the cover of a song. */
        val kept: Map<FileFormat, Kept> = emptyMap()
    ) : Choices
}

/** Formats that can be transparent. The others get a white background. */
internal val seeThrough = setOf(FileFormat.Png, FileFormat.WebP, FileFormat.Gif, FileFormat.Avif)
internal val keepsTransparency = setOf(FileFormat.Png, FileFormat.WebP)

/**
 * PNG keeps every pixel, WAV and FLAC every sample, and a text has none, so there is no quality to choose. A PDF keeps
 * what it is made of.
 */
internal fun Choices.Ready.hasQuality() = when (selection.target) {
    FileFormat.Png, FileFormat.Wav, FileFormat.Flac, FileFormat.Txt, FileFormat.Html, FileFormat.Csv -> false
    FileFormat.Pdf -> sources.any { it.kind == MediaKind.Image }
    else -> true
}

/** What an Office file loses, or null for other files. The user has to know it before the work begins. */
@get:StringRes
internal val Choices.Ready.textOnly: Int?
    get() = when {
        selection.target == FileFormat.Pdf -> null
        sources.any { it in officeTables } -> R.string.convert_values_only
        sources.any { it in officeTexts } -> R.string.convert_text_only
        else -> null
    }
private val officeTexts = setOf(FileFormat.Docx, FileFormat.Pptx, FileFormat.Odt)
private val officeTables = setOf(FileFormat.Xlsx, FileFormat.Ods)

/** One new file is made out of all of them, unless the user wants one for each photo. */
internal val Choices.Ready.joinsAll
    get() = document != null && selection.target == FileFormat.Pdf &&
        !(document.arePhotos && selection.options.document.everyPage)

/** Several pictures become one that moves. */
internal val Choices.Ready.joinsMoving
    get() = canMove && (
        selection.target == FileFormat.Gif || (selection.target == FileFormat.WebP && selection.options.moving)
        )

/** The result is a picture that moves. */
internal val Choices.Ready.isMoving
    get() = joinsMoving || (selection.target.kind == MediaKind.Image && sources.any { it.kind == MediaKind.Video })

/**
 * Without what was chosen for another format, and is not on the screen any more. What a job is told is what the user
 * can see.
 */
internal fun Choices.Ready.relevant(): Selection {
    val all = selection.options
    val target = selection.target
    val fresh = ConversionOptions(quality = all.quality)
    return selection.copy(
        options = when {
            target.kind == MediaKind.Audio -> fresh.copy(trim = all.trim)

            isMoving -> fresh.copy(
                longestSide = all.longestSide,
                framesPerSecond = all.framesPerSecond,
                trim = all.trim,
                moving = joinsMoving,
                pictureMs = all.pictureMs
            )

            // A GIF that becomes a video.
            target.kind == MediaKind.Video && sources.all { it.kind == MediaKind.Image } -> fresh

            target.kind == MediaKind.Video ->
                all.copy(longestSide = null, framesPerSecond = null, moving = false, pictureMs = fresh.pictureMs)

            else -> all.copy(framesPerSecond = null, moving = false, pictureMs = fresh.pictureMs)
        }
    )
}

/** Pages can be chosen for one new file, or for the pictures and the text of a single PDF. */
internal val Choices.Ready.showsPages
    get() = document != null && isAboutPages && document.pages.total > 1 &&
        (joinsAll || document.files.size - document.failed.size == 1)

internal val Choices.Ready.canStart
    get() = document == null || !isAboutPages || document.isReadyFor(selection.target)

/** One picture becomes another, which has choices of its own. */
internal val Choices.Ready.isAboutPictures
    get() = selection.target.kind == MediaKind.Image && sources.all { it.kind == MediaKind.Image }

/** Pages, paper and passwords matter. */
internal val Choices.Ready.isAboutPages
    get() = !isAboutPictures && selection.target.kind != MediaKind.Video &&
        sources.none { it.kind == MediaKind.Video || it.kind == MediaKind.Audio }
