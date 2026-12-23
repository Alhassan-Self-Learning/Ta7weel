package com.ta7weel.feature.convert

import androidx.compose.runtime.Immutable
import com.ta7weel.core.model.FileFormat
import com.ta7weel.engine.api.Estimate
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
        val estimate: Estimate? = null
    ) : Choices
}

/** Formats that can be transparent. The others get a white background. */
internal val seeThrough = setOf(FileFormat.Png, FileFormat.WebP, FileFormat.Gif, FileFormat.Avif)
internal val keepsTransparency = setOf(FileFormat.Png, FileFormat.WebP)

/** PNG keeps every pixel and WAV every sample, so there is no quality to choose. */
internal val FileFormat.hasQuality get() = this != FileFormat.Png && this != FileFormat.Wav
