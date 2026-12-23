package com.ta7weel.feature.convert

import androidx.compose.runtime.Immutable
import com.ta7weel.core.model.FileFormat

@Immutable
sealed interface ConvertUiState {
    data object Loading : ConvertUiState

    /** The saved presets could not be read. Choosing files still works. */
    data object Failed : ConvertUiState

    data class Ready(val presets: List<PresetUi>) : ConvertUiState
}

@Immutable
data class PresetUi(val id: String, val name: String, val source: String, val target: String)

/** What the convert sheet offers for the chosen files. */
@Immutable
internal data class ConvertOptionsUi(
    val title: String,
    val supporting: String,
    val source: String,
    val formats: List<FileFormat>,
    val hasQuality: Boolean,
    val removesLocation: Boolean,
    /** Something to know about these files, such as that some are left out. */
    val note: String? = null
)
