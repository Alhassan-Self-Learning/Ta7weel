package com.ta7weel.feature.convert

import androidx.compose.runtime.Immutable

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
data class ConvertOptionsUi(
    val title: String,
    val supporting: String,
    val source: String,
    val formats: List<String>,
    val qualities: List<String>
)
