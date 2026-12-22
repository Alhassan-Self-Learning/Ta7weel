package com.ta7weel.feature.convert

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.ta7weel.core.designsystem.format.rememberValueFormatter

/** Made-up content that shows the design. Stages 4 and 5 replace it with the user's own files. */
object ConvertSamples {
    @Composable
    fun ready() = ConvertUiState.Ready(
        listOf(
            PresetUi("video", stringResource(R.string.convert_sample_video), "MOV", "MP4"),
            PresetUi("voice", stringResource(R.string.convert_sample_voice), "OGG", "MP3"),
            PresetUi("pages", stringResource(R.string.convert_sample_pages), "JPEG", "PDF")
        )
    )

    @Composable
    fun options(): ConvertOptionsUi {
        val format = rememberValueFormatter()
        val count = 3
        return ConvertOptionsUi(
            title = pluralStringResource(R.plurals.convert_photos, count, format.count(count)),
            supporting = stringResource(R.string.convert_sample_from, format.fileSize(14_200_000)),
            source = "HEIC",
            formats = listOf("JPEG", "PNG", "WebP", "PDF"),
            qualities = listOf(
                stringResource(R.string.convert_quality_high),
                stringResource(R.string.convert_quality_balanced),
                stringResource(R.string.convert_quality_small)
            )
        )
    }
}
