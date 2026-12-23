package com.ta7weel.feature.convert

import androidx.compose.runtime.Immutable
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.MediaKind
import com.ta7weel.engine.api.PagePick

/** What is known about one of the chosen files when its pages matter. */
@Immutable
internal sealed interface FileState {
    data object Opening : FileState

    /** [wrong] when the user has entered a password that does not fit. */
    data class Locked(val wrong: Boolean) : FileState

    /** Left out of the result. */
    data class Failed(val code: ErrorCode) : FileState

    data class Open(
        val pages: Int,
        val mayChange: Boolean = true,
        val mayCopy: Boolean = true,
        /** The result will not have the password that this file has. */
        val hadPassword: Boolean = false,
        /** The user has entered a password that opens the file and gives no more rights. */
        val wrong: Boolean = false
    ) : FileState
}

@Immutable
internal data class SourceFile(val name: String, val format: FileFormat, val state: FileState = FileState.Opening)

/** Why the user has to enter a password. */
@Immutable
internal data class PasswordQuestion(val file: Int, val name: String, val wrong: Boolean, val forRights: Boolean)

/** The chosen files as documents: whether they open, and which of their pages go where. */
@Immutable
internal data class DocumentState(val files: List<SourceFile>, val pages: PageList = PageList()) {
    val isOpening get() = files.any { it.state == FileState.Opening }
    val failed get() = files.filter { it.state is FileState.Failed }

    /** The reason, when there is not a single file to go on with. */
    val problem: ErrorCode? get() = failed.takeIf {
        it.size == files.size
    }?.firstNotNullOfOrNull { (it.state as FileState.Failed).code }

    val arePhotos get() = files.all { it.format.kind == MediaKind.Image }

    /** The first file that a password has to open for [target]. */
    fun question(target: FileFormat): PasswordQuestion? {
        files.forEachIndexed { index, file ->
            val state = file.state
            if (state is FileState.Locked) return PasswordQuestion(index, file.name, state.wrong, forRights = false)
            if (state is FileState.Open && !(if (target == FileFormat.Pdf) state.mayChange else state.mayCopy)) {
                return PasswordQuestion(index, file.name, state.wrong, forRights = true)
            }
        }
        return null
    }

    fun isReadyFor(target: FileFormat) =
        !isOpening && question(target) == null && files.any { it.state is FileState.Open }

    /** Puts [state] in place, and all pages in their first order as soon as every file has settled. */
    fun with(file: Int, state: FileState): DocumentState {
        val new = files.mapIndexed { index, old -> if (index == file) old.copy(state = state) else old }
        val picks = new.flatMapIndexed { index, source ->
            List((source.state as? FileState.Open)?.pages ?: 0) { PagePick(index, it) }
        }
        return DocumentState(
            new,
            if (new.map { it.pageCount } ==
                files.map { it.pageCount }
            ) {
                pages
            } else {
                PageList.of(picks)
            }
        )
    }

    private val SourceFile.pageCount get() = (state as? FileState.Open)?.pages
}
