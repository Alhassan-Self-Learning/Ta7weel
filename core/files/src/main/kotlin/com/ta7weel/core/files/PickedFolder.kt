package com.ta7weel.core.files

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.FolderProblem
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException

/**
 * A folder the user picked with the system's folder picker. It can be on an SD card or belong to another app.
 *
 * There is no "pending" here. A file is written under a hidden temporary name and renamed when it is complete.
 */
internal class PickedFolder(private val resolver: ContentResolver) {
    private val beingWritten: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun keepAccess(folder: Uri) = resolver.takePersistableUriPermission(folder, READ_AND_WRITE)

    fun releaseAccess(folder: Uri) = try {
        resolver.releasePersistableUriPermission(folder, READ_AND_WRITE)
    } catch (_: SecurityException) {
        // It is gone already, which is what was wanted.
    }

    fun findProblem(folder: Uri): FolderProblem? {
        val granted = resolver.persistedUriPermissions.any {
            it.uri == folder && it.isReadPermission && it.isWritePermission
        }
        if (!granted) return FolderProblem.AccessLost
        return try {
            val flags = flags(rootOf(folder))
            when {
                flags == null -> FolderProblem.NotFound
                flags and Document.FLAG_DIR_SUPPORTS_CREATE == 0 -> FolderProblem.ReadOnly
                else -> null
            }
        } catch (_: SecurityException) {
            FolderProblem.AccessLost
        } catch (_: RuntimeException) {
            // What Android's own provider throws for a folder that no longer exists.
            FolderProblem.NotFound
        }
    }

    fun nameOfFolder(folder: Uri): String? = nameOf(rootOf(folder))

    suspend fun save(
        folder: Uri,
        file: File,
        name: String,
        format: FileFormat,
        onBytes: (Long) -> Unit
    ): PublishedFile = save(folder, Source(file.length()) { file.inputStream() }, name, format.mimeType, onBytes)

    /** What to copy. The size is null when nobody knows it before the end. */
    class Source(val size: Long?, val open: () -> InputStream)

    /** Throws [FolderProblemException] when the folder is to blame, and leaves nothing behind in it. */
    suspend fun save(
        folder: Uri,
        source: Source,
        name: String,
        mimeType: String,
        onBytes: (Long) -> Unit
    ): PublishedFile {
        findProblem(folder)?.let { throw FolderProblemException(it) }
        val temporaryName = "$TEMPORARY_START${UUID.randomUUID()}$TEMPORARY_END"
        beingWritten += temporaryName
        var unfinished: Uri? = null
        try {
            val root = rootOf(folder)
            val temporary = create(root, "application/octet-stream", temporaryName)
            unfinished = temporary
            val canRename = (flags(temporary) ?: 0) and Document.FLAG_SUPPORTS_RENAME != 0
            val size: Long
            val document = if (canRename) {
                size = write(source, temporary, onBytes)
                // Null means that the address stays the same.
                DocumentsContract.renameDocument(resolver, temporary, freeName(folder, name)) ?: temporary
            } else {
                // Some online storage cannot rename. Then the file has its final name from the start.
                delete(temporary)
                create(root, mimeType, freeName(folder, name)).also {
                    unfinished = it
                    size = write(source, it, onBytes)
                }
            }
            unfinished = null
            return PublishedFile(document, nameOf(document) ?: name, size, nameOf(root))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw FolderProblemException(explain(folder, e), e)
        } finally {
            unfinished?.let(::delete)
            beingWritten -= temporaryName
        }
    }

    /** In every folder that Ta7weel may still use, because a file can be moved to another than the chosen one. */
    fun removeUnfinished() = resolver.persistedUriPermissions.map { it.uri }
        .filter(DocumentsContract::isTreeUri)
        .forEach(::removeUnfinished)

    /** The new address and name, or null when this storage cannot rename. */
    fun rename(document: Uri, name: String): Pair<Uri, String>? {
        if ((flags(document) ?: throw FileNotFoundException()) and Document.FLAG_SUPPORTS_RENAME == 0) return null
        val current = nameOf(document)
        if (current == name) return document to name
        val taken = children(document).map { (_, child) -> child.lowercase() }.toSet() - current.orEmpty().lowercase()
        val free = SafeName.firstFree(name) { it.lowercase() in taken }
        val renamed = DocumentsContract.renameDocument(resolver, document, free) ?: document
        return renamed to (nameOf(renamed) ?: name)
    }

    /** Every file of the folder, or null when nobody can say now what is in it. */
    fun list(folder: Uri): Set<Uri>? = when (findProblem(folder)) {
        FolderProblem.NotFound -> emptySet()

        null, FolderProblem.ReadOnly -> try {
            children(folder).map { (document, _) -> document }.toSet()
        } catch (_: RuntimeException) {
            null
        }

        else -> null
    }

    fun removeUnfinished(folder: Uri) {
        if (findProblem(folder) != null) return
        try {
            children(folder)
                .filter { (_, name) -> name.startsWith(TEMPORARY_START) && name.endsWith(TEMPORARY_END) }
                .filterNot { (_, name) -> name in beingWritten }
                .forEach { (document, _) -> delete(document) }
        } catch (_: RuntimeException) {
            // The folder went away in the meantime. The next start tries again.
        }
    }

    private fun explain(folder: Uri, cause: Exception): FolderProblem = when {
        cause.isStorageFull() -> FolderProblem.Full
        cause is SecurityException -> FolderProblem.AccessLost
        else -> findProblem(folder) ?: FolderProblem.CannotWrite
    }

    private fun create(root: Uri, mimeType: String, name: String): Uri =
        DocumentsContract.createDocument(resolver, root, mimeType, name)
            ?: throw IOException("The folder refused a new file")

    private suspend fun write(source: Source, document: Uri, onBytes: (Long) -> Unit): Long {
        val descriptor = resolver.openFileDescriptor(document, "w") ?: throw FileNotFoundException("No new file")
        return descriptor.use {
            val output = FileOutputStream(it.fileDescriptor)
            val copied = source.open().use { input -> input.copyAll(output, onBytes) }
            try {
                it.fileDescriptor.sync()
            } catch (_: IOException) {
                // Online storage hands over a pipe, which cannot be synced.
            }
            if (source.size != null && copied != source.size) {
                throw IOException("Copied $copied of ${source.size} bytes")
            }
            copied
        }
    }

    private fun freeName(folder: Uri, name: String): String {
        val taken = children(folder).map { (_, child) -> child.lowercase() }.toSet()
        return SafeName.firstFree(name) { it.lowercase() in taken }
    }

    private fun children(folder: Uri): List<Pair<Uri, String>> {
        val list = DocumentsContract.buildChildDocumentsUriUsingTree(
            folder,
            DocumentsContract.getTreeDocumentId(folder)
        )
        return read(list, Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME)
            .mapNotNull { (id, name) ->
                id?.let { DocumentsContract.buildDocumentUriUsingTree(folder, it) to name.orEmpty() }
            }
    }

    private fun flags(document: Uri): Int? =
        read(document, Document.COLUMN_FLAGS).firstOrNull()?.let { (flags) -> flags?.toIntOrNull() ?: 0 }

    private fun nameOf(document: Uri): String? = try {
        read(document, Document.COLUMN_DISPLAY_NAME).firstOrNull()?.single()
    } catch (_: RuntimeException) {
        null
    }

    /** One list of values for each row. Some storage apps return other columns than they were asked for. */
    private fun read(address: Uri, vararg columns: String): List<List<String?>> = buildList {
        resolver.query(address, columns, null, null)?.use { cursor ->
            val indices = columns.map(cursor::getColumnIndex)
            while (cursor.moveToNext()) add(indices.map { if (it < 0) null else cursor.getString(it) })
        }
    }

    fun delete(document: Uri) {
        try {
            DocumentsContract.deleteDocument(resolver, document)
        } catch (_: FileNotFoundException) {
            // Already gone.
        } catch (_: RuntimeException) {
            // The folder is out of reach. removeUnfinished tries again at the next start.
        }
    }

    private fun rootOf(folder: Uri): Uri =
        DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))

    internal companion object {
        const val TEMPORARY_START = ".ta7weel-"
        const val TEMPORARY_END = ".part"
        private const val READ_AND_WRITE =
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    }
}
