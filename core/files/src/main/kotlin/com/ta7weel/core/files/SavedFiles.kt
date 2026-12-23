package com.ta7weel.core.files

import android.app.RecoverableSecurityException
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import com.ta7weel.core.model.FolderProblem
import java.io.FileNotFoundException
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Android's own question to the user, for a file that Ta7weel did not make itself. After a reinstall that is
 * every file from before.
 */
class ConsentRequest(
    val sender: IntentSender,
    /** What the question is about. */
    val files: List<Uri>,
    /** True when Android deletes the files itself after a yes. Otherwise the same call has to be made again. */
    val completes: Boolean
)

/** What became of a request to delete. Every file is in exactly one place. */
class DeleteResult(
    /** These are gone, also when they were gone before. */
    val deleted: List<Uri> = emptyList(),
    /** Ask this. Null when nothing needs it. */
    val consent: ConsentRequest? = null,
    /** These need the user as well, but Android 10 asks for one file at a time. */
    val afterwards: List<Uri> = emptyList(),
    /** Only a file manager can delete these. */
    val refused: List<Uri> = emptyList()
)

/** What became of a request to rename or move one file. */
sealed interface ChangeResult {
    /** [originalStays] is true when a moved file could not be removed from its old place. */
    data class Done(val uri: Uri, val name: String, val originalStays: Boolean = false) : ChangeResult

    data class Ask(val consent: ConsentRequest) : ChangeResult

    /** The file is not there any more. */
    data object Gone : ChangeResult

    data object Refused : ChangeResult

    data class BadFolder(val problem: FolderProblem) : ChangeResult
}

/** Checks, renames, moves and deletes files that Ta7weel saved before. Get it from [Publisher.saved]. */
class SavedFiles internal constructor(
    private val resolver: ContentResolver,
    private val pickedFolder: PickedFolder,
    private val io: CoroutineDispatcher,
    /** Android 10 keeps a file in its list for a while after it was deleted by its path. */
    private val listIsExact: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
) {
    /**
     * Says for each file whether it is missing, which includes the trash. What cannot be found out now is left
     * out, such as the files of a folder that Ta7weel may no longer open.
     */
    suspend fun findMissing(files: Collection<Uri>): Map<Uri, Boolean> = withContext(io) {
        val (documents, media) = files.partition(DocumentsContract::isTreeUri)
        buildMap {
            documents.groupBy { checkNotNull(folderOf(it)) }.forEach { (folder, inFolder) ->
                currentCoroutineContext().ensureActive()
                pickedFolder.list(folder)?.let { there -> inFolder.forEach { put(it, it !in there) } }
            }
            media.groupBy(::collectionOf).forEach { (collection, inCollection) ->
                if (collection == null) return@forEach
                inCollection.chunked(AT_ONCE).forEach { some ->
                    currentCoroutineContext().ensureActive()
                    val listed = listed(collection, some) ?: return@forEach
                    some.forEach { file -> isMissing(file, file in listed)?.let { put(file, it) } }
                }
            }
        }
    }

    /** The files that Android's media list shows to Ta7weel. Null when there is no answer. */
    private fun listed(collection: Uri, files: List<Uri>): Set<Uri>? = try {
        // The numbers are checked by parseId, so no text of anybody else gets into the question.
        val ids = files.joinToString(",") { ContentUris.parseId(it).toString() }
        resolver.query(collection, arrayOf(MediaColumns._ID), "${MediaColumns._ID} IN ($ids)", null, null)?.use {
            buildSet { while (it.moveToNext()) add(ContentUris.withAppendedId(collection, it.getLong(0))) }
        }
    } catch (_: RuntimeException) {
        null
    }

    private fun isMissing(file: Uri, isListed: Boolean): Boolean? {
        if (isListed && listIsExact) return false
        return when (look(file)) {
            // It is in the trash, unless the list is not to be trusted.
            Presence.Readable -> listIsExact

            Presence.Gone -> true

            Presence.Foreign -> false

            Presence.Unknown -> null
        }
    }

    private enum class Presence { Readable, Gone, Foreign, Unknown }

    private fun look(file: Uri): Presence = try {
        resolver.openFileDescriptor(file, "r")?.close()
        Presence.Readable
    } catch (_: FileNotFoundException) {
        Presence.Gone
    } catch (_: SecurityException) {
        Presence.Foreign
    } catch (_: IOException) {
        Presence.Unknown
    } catch (_: RuntimeException) {
        Presence.Unknown
    }

    /** Deletes what it can, and says what the user has to be asked. The caller has asked once already. */
    suspend fun delete(files: List<Uri>): DeleteResult = withContext(io) {
        val deleted = mutableListOf<Uri>()
        val refused = mutableListOf<Uri>()
        val foreign = mutableListOf<Uri>()
        var question: ConsentRequest? = null
        files.forEach { file ->
            currentCoroutineContext().ensureActive()
            when (val outcome = deleteOne(file)) {
                Outcome.Done -> deleted += file

                Outcome.Refused -> refused += file

                is Outcome.NeedsUser -> if (question == null && outcome.sender != null) {
                    question = ConsentRequest(outcome.sender, listOf(file), completes = false)
                } else {
                    foreign += file
                }
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && foreign.isNotEmpty()) {
            val now = foreign.take(AT_ONCE)
            val asked = askToDelete(now)
            DeleteResult(deleted, asked, foreign.drop(AT_ONCE), if (asked == null) refused + now else refused)
        } else {
            DeleteResult(deleted, question, foreign, refused)
        }
    }

    private sealed interface Outcome {
        data object Done : Outcome

        data object Refused : Outcome

        /** On Android 10 the refusal brings the question with it. */
        class NeedsUser(val sender: IntentSender?) : Outcome
    }

    private fun deleteOne(file: Uri): Outcome = try {
        if (DocumentsContract.isTreeUri(file)) {
            if (DocumentsContract.deleteDocument(resolver, file)) Outcome.Done else Outcome.Refused
        } else {
            resolver.delete(file, null, null)
            Outcome.Done
        }
    } catch (_: FileNotFoundException) {
        if (isGone(file)) Outcome.Done else Outcome.Refused
    } catch (e: SecurityException) {
        when {
            DocumentsContract.isTreeUri(file) -> Outcome.Refused
            look(file) == Presence.Gone -> Outcome.Done
            else -> needsUser(e)
        }
    } catch (_: RuntimeException) {
        // What Android's own storage throws for a document that is no longer there.
        if (isGone(file)) Outcome.Done else Outcome.Refused
    }

    /**
     * True only when the file is certainly not there. A document on a memory card that was taken out cannot be
     * found either, and it will be back with the card.
     */
    private fun isGone(file: Uri): Boolean {
        val folder = folderOf(file) ?: return look(file) == Presence.Gone
        return pickedFolder.list(folder)?.let { file !in it } ?: false
    }

    private fun needsUser(e: SecurityException): Outcome {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) return Outcome.NeedsUser(null)
        val sender = (e as? RecoverableSecurityException)?.userAction?.actionIntent?.intentSender
        return if (sender == null) Outcome.Refused else Outcome.NeedsUser(sender)
    }

    /** Null when Android does not ask about this kind of file, which is so for everything in Download. */
    private fun askToDelete(files: List<Uri>): ConsentRequest? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return try {
            ConsentRequest(MediaStore.createDeleteRequest(resolver, files).intentSender, files, completes = true)
        } catch (_: RuntimeException) {
            null
        }
    }

    /** [name] must come from [SafeName.renamed]. A name that is taken gets a number. */
    suspend fun rename(file: Uri, name: String): ChangeResult = withContext(io) {
        try {
            if (DocumentsContract.isTreeUri(file)) {
                pickedFolder.rename(file, name)?.let { (uri, newName) -> ChangeResult.Done(uri, newName) }
                    ?: ChangeResult.Refused
            } else {
                renameMedia(file, name)
            }
        } catch (_: FileNotFoundException) {
            goneOrRefused(file)
        } catch (e: SecurityException) {
            if (DocumentsContract.isTreeUri(file)) ChangeResult.Refused else askToWrite(file, e)
        } catch (_: RuntimeException) {
            goneOrRefused(file)
        }
    }

    private fun goneOrRefused(file: Uri) = if (isGone(file)) ChangeResult.Gone else ChangeResult.Refused

    private fun renameMedia(file: Uri, name: String): ChangeResult {
        val (current, folder) = placeOf(file) ?: return whenNotListed(file)
        if (current == name) return ChangeResult.Done(file, name)
        val taken = namesBeside(file, folder) - current.lowercase()
        val values = ContentValues().apply {
            put(MediaColumns.DISPLAY_NAME, SafeName.firstFree(name) { it.lowercase() in taken })
        }
        if (resolver.update(file, values, null, null) != 1) return ChangeResult.Gone
        return ChangeResult.Done(file, placeOf(file)?.first ?: name)
    }

    /** Android hides files of other apps, so this one is either gone or needs the user. */
    private fun whenNotListed(file: Uri): ChangeResult = when (look(file)) {
        Presence.Foreign -> askToWrite(file, null)
        Presence.Gone, Presence.Readable -> ChangeResult.Gone
        Presence.Unknown -> ChangeResult.Refused
    }

    private fun askToWrite(file: Uri, refusal: SecurityException?): ChangeResult {
        if (look(file) == Presence.Gone) return ChangeResult.Gone
        val sender = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                MediaStore.createWriteRequest(resolver, listOf(file)).intentSender
            } else {
                (refusal as? RecoverableSecurityException)?.userAction?.actionIntent?.intentSender
            }
        } catch (_: RuntimeException) {
            null
        } ?: return ChangeResult.Refused
        return ChangeResult.Ask(ConsentRequest(sender, listOf(file), completes = false))
    }

    /** The name, and the path of the folder. */
    private fun placeOf(file: Uri): Pair<String, String>? {
        val columns = arrayOf(MediaColumns.DISPLAY_NAME, MediaColumns.RELATIVE_PATH)
        return resolver.query(file, columns, null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0).orEmpty() to it.getString(1).orEmpty() else null
        }
    }

    private fun namesBeside(file: Uri, folder: String): Set<String> {
        val collection = collectionOf(file) ?: return emptySet()
        val where = "${MediaColumns.RELATIVE_PATH} = ?"
        return buildSet {
            resolver.query(collection, arrayOf(MediaColumns.DISPLAY_NAME), where, arrayOf(folder), null)?.use {
                while (it.moveToNext()) it.getString(0)?.lowercase()?.let(::add)
            }
        }
    }

    /**
     * Copies a file to a folder the user picked, and then deletes it from its old place.
     *
     * [onCopied] is called in between. Write the new address down there, or a crash would lose the file for the user.
     */
    suspend fun move(
        file: Uri,
        name: String,
        mimeType: String,
        folder: Uri,
        onCopied: suspend (PublishedFile) -> Unit
    ): ChangeResult = withContext(io) {
        val size = try {
            resolver.openFileDescriptor(file, "r")?.use { it.statSize }?.takeIf { it >= 0 }
        } catch (_: FileNotFoundException) {
            return@withContext goneOrRefused(file)
        } catch (_: IOException) {
            return@withContext ChangeResult.Refused
        } catch (_: RuntimeException) {
            return@withContext ChangeResult.Refused
        }
        val source = PickedFolder.Source(size) {
            resolver.openInputStream(file) ?: throw FileNotFoundException("The file is gone")
        }
        try {
            val copy = pickedFolder.save(folder, source, name, mimeType) {}
            onCopied(copy)
            ChangeResult.Done(copy.uri, copy.name, originalStays = deleteOne(file) != Outcome.Done)
        } catch (e: FolderProblemException) {
            ChangeResult.BadFolder(e.problem)
        }
    }

    /** The address of the list that an address with a number at its end belongs to. */
    private fun collectionOf(file: Uri): Uri? =
        if (file.authority == MediaStore.AUTHORITY && file.lastPathSegment?.toLongOrNull() != null) {
            file.buildUpon().path(file.path?.substringBeforeLast('/')).build()
        } else {
            null
        }

    companion object {
        /** Android refuses questions about more than 2000 files, and SQL lists of more than about 1000. */
        private const val AT_ONCE = 500

        /** The picked folder that a file is in, or null for the shared folders. */
        fun folderOf(file: Uri): Uri? = if (DocumentsContract.isTreeUri(file)) {
            DocumentsContract.buildTreeDocumentUri(file.authority, DocumentsContract.getTreeDocumentId(file))
        } else {
            null
        }
    }
}
