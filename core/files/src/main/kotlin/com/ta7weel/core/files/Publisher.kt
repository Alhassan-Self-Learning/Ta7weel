package com.ta7weel.core.files

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.FolderProblem
import java.io.File
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** A verified result in the staging area, ready to be given to the user. */
data class FinishedFile(
    val file: File,
    /** The name of the input. The name of the result is built from it. */
    val originalName: String,
    val format: FileFormat,
    /** Added to the name in brackets. */
    val preset: String? = null
)

data class PublishedFile(
    val uri: Uri,
    /** The final name, which can have a number added. */
    val name: String,
    val size: Long,
    /** Where it is, in the words of a file manager, such as `Movies/Ta7weel`. Null when the storage does not say. */
    val folder: String? = null,
    /** Set when the file went to the shared media folders because the picked folder could not be used. */
    val folderProblem: FolderProblem? = null
)

/**
 * Copies finished files to where the user can see them.
 *
 * A file appears complete or not at all. Use one publisher for the whole app, because [removeUnfinished] leaves
 * alone what the same publisher is still writing.
 */
class Publisher(context: Context, private val io: CoroutineDispatcher = Dispatchers.IO) {
    private val sharedFolders = SharedFolders(context.contentResolver, context.packageName)
    private val pickedFolder = PickedFolder(context.contentResolver)

    /** The files that are there already. */
    val saved = SavedFiles(context.contentResolver, pickedFolder, io)

    /**
     * Saves to [folder], or to `Pictures`, `Movies`, `Music` or `Download` when it is null or cannot be used.
     *
     * Throws [FileProblem] when the phone cannot store the file at all. [FinishedFile.file] is never changed.
     */
    suspend fun publish(finished: FinishedFile, folder: Uri? = null, onBytes: (Long) -> Unit = {}): PublishedFile =
        withContext(io) {
            val file = finished.file
            if (!file.isFile) throw FileProblem(ErrorCode.CannotSave, "There is no finished file")
            val name = SafeName.forOutput(finished.originalName, finished.preset, finished.format)
            val problem = folder?.let {
                try {
                    return@withContext pickedFolder.save(it, file, name, finished.format, onBytes)
                } catch (e: FolderProblemException) {
                    e.problem
                }
            }
            sharedFolders.save(file, name, finished.format, onBytes).copy(folderProblem = problem)
        }

    /** Takes back a file that was published by a job which then failed or was cancelled. */
    suspend fun remove(file: Uri): Unit = withContext(io) {
        if (DocumentsContract.isTreeUri(file)) pickedFolder.delete(file) else sharedFolders.deleteQuietly(file)
    }

    /** Null when files can be saved to [folder]. Call it before a job starts, to warn early. */
    suspend fun findProblem(folder: Uri): FolderProblem? = withContext(io) { pickedFolder.findProblem(folder) }

    /** The name a file manager shows for [folder]. Null when its storage does not answer. */
    suspend fun nameOf(folder: Uri): String? = withContext(io) { pickedFolder.nameOfFolder(folder) }

    /** Keeps the permission for a folder the user has just picked, also after the phone restarts. */
    fun keepAccess(folder: Uri) = pickedFolder.keepAccess(folder)

    fun releaseAccess(folder: Uri) = pickedFolder.releaseAccess(folder)

    /**
     * Waits until the shared storage is there, which takes a moment after the phone was restarted. Until then every
     * file in it looks as if it were gone. Gives up after [atMost], because a broken storage never comes.
     */
    suspend fun awaitStorage(atMost: Duration = 1.minutes): Boolean = withContext(io) {
        withTimeoutOrNull(atMost) {
            while (!sharedFolders.areThere()) delay(LOOK_AGAIN)
            true
        } ?: false
    }

    /** Deletes what was half written when the app was killed. Call when the app starts. */
    suspend fun removeUnfinished(folder: Uri? = null) = withContext(io) {
        sharedFolders.removeUnfinished()
        folder?.let(pickedFolder::removeUnfinished)
        pickedFolder.removeUnfinished()
    }

    private companion object {
        val LOOK_AGAIN = 250.milliseconds
    }
}

internal class FolderProblemException(val problem: FolderProblem, cause: Throwable? = null) :
    IOException("The picked folder cannot be used: $problem", cause)
