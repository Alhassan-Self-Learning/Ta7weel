package com.ta7weel.feature.library

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import com.ta7weel.core.database.OutputEntity
import com.ta7weel.core.designsystem.component.Fact
import com.ta7weel.core.designsystem.component.FileKind
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.MediaKind

/** What the user chose to see. */
@Immutable
data class LibraryView(
    val filter: LibraryFilter = LibraryFilter.All,
    val sort: LibrarySort = LibrarySort.Newest,
    /** What is typed into the search field. Null while the field is closed. */
    val search: String? = null
)

@Immutable
sealed interface LibraryUiState {
    data object Loading : LibraryUiState

    data object Failed : LibraryUiState

    data class Ready(
        val view: LibraryView,
        /** In the order on the screen. Texts are made when an item is drawn, because there can be thousands. */
        val items: List<LibraryItem>,
        /** The files that are ticked. Null while none are being chosen. */
        val ticked: Set<String>? = null,
        /** What an engine on this phone can convert once more. */
        val readable: Set<FileFormat> = emptySet()
    ) : LibraryUiState {
        val files: List<OutputEntity> get() = items.mapNotNull { (it as? LibraryItem.File)?.file }
        val tickedFiles: List<OutputEntity> get() = files.filter { it.id in ticked.orEmpty() }
        val isNarrowed: Boolean get() = view.filter != LibraryFilter.All || !view.search.isNullOrBlank()
    }
}

/** One thing in the grid. */
@Immutable
sealed interface LibraryItem {
    /** Stays the same for as long as the item does. */
    val key: String

    data class Header(val period: Period) : LibraryItem {
        override val key get() = period.toString()
    }

    data class File(val file: OutputEntity) : LibraryItem {
        override val key get() = file.id
    }
}

/** When files were made. */
sealed interface Period {
    data object Today : Period

    data object ThisWeek : Period

    data object ThisMonth : Period

    /** [start] is the first moment of the month, in milliseconds since 1970. */
    data class Month(val start: Long) : Period
}

/** One file in words. */
@Immutable
data class FileUi(
    val name: String,
    val source: String,
    val format: String,
    val detail: String,
    val kind: FileKind,
    val facts: List<Fact>,
    val missing: Boolean = false
)

enum class LibraryFilter(@param:StringRes val label: Int, val kind: MediaKind?) {
    All(R.string.library_all, null),
    Photos(R.string.library_photos, MediaKind.Image),
    Videos(R.string.library_videos, MediaKind.Video),
    Audio(R.string.library_audio, MediaKind.Audio),
    Documents(R.string.library_documents, MediaKind.Document)
}

enum class LibrarySort(@param:StringRes val label: Int) {
    Newest(R.string.library_sort_newest),
    Oldest(R.string.library_sort_oldest),
    Largest(R.string.library_sort_largest),
    Name(R.string.library_sort_name)
}

/** What the user can do with one or more files. */
enum class FileAction { Open, Share, ConvertAgain, Rename, Move, Delete, RemoveFromList }

/** The actions that make sense for all of [files] together. */
fun actionsFor(files: List<OutputEntity>, readable: Set<FileFormat>): List<FileAction> = when {
    files.isEmpty() -> emptyList()

    files.all { it.missing } -> listOf(FileAction.RemoveFromList)

    files.any { it.missing } -> listOf(FileAction.Delete)

    else -> FileAction.entries.filter {
        when (it) {
            FileAction.Open, FileAction.Rename -> files.size == 1
            FileAction.ConvertAgain -> files.all { file -> file.format in readable }
            FileAction.Share, FileAction.Move, FileAction.Delete -> true
            FileAction.RemoveFromList -> false
        }
    }
}

/** Two formats can share a type, such as OGG and Opus. The name then says which one it is. */
internal val OutputEntity.format: FileFormat?
    get() {
        val named = FileFormat.fromName(name)
        return named?.takeIf { it.mimeType == mimeType } ?: FileFormat.fromMimeType(mimeType) ?: named
    }

internal val OutputEntity.kind: MediaKind
    get() = format?.kind ?: when (mimeType.substringBefore('/')) {
        "image" -> MediaKind.Image
        "video" -> MediaKind.Video
        "audio" -> MediaKind.Audio
        else -> MediaKind.Document
    }
