package com.ta7weel.feature.convert

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

/** Made-up content that shows the design. Stage 5 replaces it with the user's own presets. */
object ConvertSamples {
    @Composable
    fun ready() = ConvertUiState.Ready(
        listOf(
            PresetUi("video", stringResource(R.string.convert_sample_video), "MOV", "MP4"),
            PresetUi("voice", stringResource(R.string.convert_sample_voice), "OGG", "MP3"),
            PresetUi("pages", stringResource(R.string.convert_sample_pages), "JPEG", "PDF")
        )
    )
}
