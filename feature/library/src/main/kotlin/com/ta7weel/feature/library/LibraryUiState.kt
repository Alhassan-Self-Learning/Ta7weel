package com.ta7weel.feature.library

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import com.ta7weel.core.designsystem.component.Fact
import com.ta7weel.core.designsystem.component.FileKind

@Immutable
sealed interface LibraryUiState {
    data object Loading : LibraryUiState

    data object Failed : LibraryUiState

    data class Ready(val groups: List<FileGroup>) : LibraryUiState {
        fun file(id: String): FileUi? = groups.flatMap { it.files }.find { it.id == id }
    }
}

/** Files from one period, such as today. */
@Immutable
data class FileGroup(val title: String, val files: List<FileUi>)

@Immutable
data class FileUi(
    val id: String,
    val name: String,
    val source: String,
    val format: String,
    val detail: String,
    val kind: FileKind,
    val facts: List<Fact>,
    val missing: Boolean = false
)

enum class LibraryFilter(@param:StringRes val label: Int, val kind: FileKind?) {
    All(R.string.library_all, null),
    Photos(R.string.library_photos, FileKind.Image),
    Videos(R.string.library_videos, FileKind.Video),
    Audio(R.string.library_audio, FileKind.Audio),
    Documents(R.string.library_documents, FileKind.Document)
}

enum class FileAction { Open, Share, ConvertAgain, Delete }
