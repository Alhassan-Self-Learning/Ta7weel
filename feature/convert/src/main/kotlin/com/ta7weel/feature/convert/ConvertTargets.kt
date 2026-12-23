package com.ta7weel.feature.convert

import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.MediaKind

/**
 * Sample formats for the sheet. From Stage 5 the engines say what they can write on this phone.
 *
 * All files of a batch get the same format, so only formats that suit every one of them are offered. That can
 * be none, for example for a song together with a photo.
 */
internal fun targetsFor(sources: List<FileFormat>): List<FileFormat> {
    val shared = sources.distinct().map(::targetsOf).reduceOrNull { common, more -> common.filter { it in more } }
    return shared.orEmpty().filterNot { target -> sources.all { it == target } }
}

private fun targetsOf(source: FileFormat): List<FileFormat> = when (source.kind) {
    MediaKind.Image -> listOf(FileFormat.Jpeg, FileFormat.Png, FileFormat.WebP, FileFormat.Pdf)

    MediaKind.Video -> listOf(FileFormat.Mp4, FileFormat.M4a, FileFormat.Gif)

    MediaKind.Audio -> listOf(FileFormat.Mp3, FileFormat.M4a, FileFormat.Wav)

    MediaKind.Document -> if (source == FileFormat.Pdf) {
        listOf(FileFormat.Txt, FileFormat.Jpeg, FileFormat.Png)
    } else {
        listOf(FileFormat.Pdf, FileFormat.Txt)
    }
}
