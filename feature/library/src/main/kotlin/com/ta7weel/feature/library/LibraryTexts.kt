package com.ta7weel.feature.library

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalResources
import com.ta7weel.core.database.OutputEntity
import com.ta7weel.core.designsystem.component.Fact
import com.ta7weel.core.designsystem.component.FileKind
import com.ta7weel.core.designsystem.format.ValueFormatter
import com.ta7weel.core.designsystem.format.rememberValueFormatter
import com.ta7weel.core.model.FolderProblem
import com.ta7weel.core.model.MediaKind

/** Turns files and what happened to them into words, in the language on screen. */
internal class LibraryTexts(private val resources: Resources, private val format: ValueFormatter) {
    fun file(file: OutputEntity): FileUi {
        val size = format.fileSize(file.size)
        val length = file.durationMs?.let { format.duration((it + 500) / 1000) }
        return FileUi(
            name = file.name,
            source = file.sourceFormat?.label ?: text(R.string.library_source_link),
            format = file.format?.label ?: file.name.substringAfterLast('.', "").uppercase(),
            detail = if (length == null) size else resources.getString(R.string.library_size_length, size, length),
            kind = when (file.kind) {
                MediaKind.Image -> FileKind.Image
                MediaKind.Video -> FileKind.Video
                MediaKind.Audio -> FileKind.Audio
                MediaKind.Document -> FileKind.Document
            },
            facts = listOfNotNull(
                Fact(text(R.string.library_fact_size), size),
                length?.let { Fact(text(R.string.library_fact_length), it) },
                dimensions(file)?.let { Fact(text(R.string.library_fact_dimensions), it) },
                Fact(text(R.string.library_fact_created), format.day(file.createdAt)),
                file.folder?.let { Fact(text(R.string.library_fact_folder), it) }
            ),
            missing = file.missing
        )
    }

    /** Kept in one piece, because Arabic would otherwise read it from the other side. */
    private fun dimensions(file: OutputEntity): String? {
        val width = file.width ?: return null
        val height = file.height ?: return null
        return "\u2066$width × $height\u2069"
    }

    fun period(period: Period): String = when (period) {
        Period.Today -> text(R.string.library_today)
        Period.ThisWeek -> text(R.string.library_this_week)
        Period.ThisMonth -> text(R.string.library_this_month)
        is Period.Month -> format.month(period.start)
    }

    fun files(count: Int): String = counted(R.plurals.library_files, count)

    fun message(message: LibraryMessage): String = when (message) {
        is LibraryMessage.Deleted -> counted(R.plurals.library_deleted, message.count)

        is LibraryMessage.Moved -> counted(R.plurals.library_moved, message.count)

        is LibraryMessage.OriginalsStay -> counted(R.plurals.library_originals_stay, message.count)

        is LibraryMessage.BadFolder -> text(problem(message.problem))

        LibraryMessage.NotMoved -> text(R.string.library_not_moved)

        LibraryMessage.NotRenamed -> text(R.string.library_not_renamed)

        LibraryMessage.Gone -> text(R.string.library_gone)

        LibraryMessage.NothingOpensIt -> text(R.string.library_open_nothing)

        is LibraryMessage.TooMany ->
            resources.getString(R.string.library_too_many, format.count(message.most))
    }

    private fun problem(problem: FolderProblem): Int = when (problem) {
        FolderProblem.AccessLost -> R.string.library_folder_access
        FolderProblem.NotFound -> R.string.library_folder_missing
        FolderProblem.ReadOnly -> R.string.library_folder_read_only
        FolderProblem.Full -> R.string.library_folder_full
        FolderProblem.CannotWrite -> R.string.library_folder_failed
    }

    fun moving(done: Int, total: Int): String =
        resources.getString(R.string.library_moving, format.count(done), format.count(total))

    fun counted(plural: Int, count: Int): String = resources.getQuantityString(plural, count, format.count(count))

    private fun text(id: Int): String = resources.getString(id)
}

@Composable
internal fun rememberLibraryTexts(): LibraryTexts {
    val resources = LocalResources.current
    val format = rememberValueFormatter()
    return remember(resources, format) { LibraryTexts(resources, format) }
}
