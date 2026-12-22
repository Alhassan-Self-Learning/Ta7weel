package com.ta7weel.core.files

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException
import org.robolectric.Robolectric

/** Another app that shares files, honestly or not. */
class SharingApp : ContentProvider() {
    class Shared(val name: String?, val size: Long?, val type: String?, val file: File?)

    val shared = mutableMapOf<String, Shared>()

    /** Thrown by every call, the way a revoked permission or a crash in the other app is. */
    var failure: RuntimeException? = null

    private fun find(uri: Uri): Shared? {
        failure?.let { throw it }
        return shared[uri.lastPathSegment]
    }

    override fun onCreate() = true

    override fun getType(uri: Uri) = find(uri)?.type

    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? =
        find(uri)?.let {
            MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply {
                addRow(arrayOf<Any?>(it.name, it.size))
            }
        }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val file = find(uri)?.file ?: throw FileNotFoundException()
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun insert(uri: Uri, values: ContentValues?) = null

    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0

    override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<out String>?) = 0

    companion object {
        const val AUTHORITY = "org.example.sharing"

        fun install(authority: String = AUTHORITY): SharingApp =
            Robolectric.buildContentProvider(SharingApp::class.java).create(authority).get()
    }
}

/** A storage app with one folder, which really stores its files in [root]. */
class StorageApp : DocumentsProvider() {
    lateinit var root: File
    var readOnly = false
    var canRename = true
    var onOpen: () -> Unit = {}

    private fun file(id: String) = if (id == ROOT) root else File(root, id)

    private fun cursor(files: List<Pair<String, File>>) = MatrixCursor(
        arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_FLAGS)
    ).apply {
        files.forEach { (id, file) ->
            if (!file.exists()) throw FileNotFoundException(id)
            val flags = when {
                file.isDirectory -> if (readOnly) 0 else Document.FLAG_DIR_SUPPORTS_CREATE
                canRename -> Document.FLAG_SUPPORTS_RENAME or Document.FLAG_SUPPORTS_DELETE
                else -> Document.FLAG_SUPPORTS_DELETE
            }
            addRow(arrayOf<Any?>(id, file.name, flags))
        }
    }

    override fun onCreate() = true

    override fun queryRoots(projection: Array<out String>?): Cursor = MatrixCursor(arrayOf(Root.COLUMN_ROOT_ID))

    override fun queryDocument(id: String, projection: Array<out String>?): Cursor = cursor(listOf(id to file(id)))

    override fun queryChildDocuments(id: String, projection: Array<out String>?, order: String?): Cursor =
        cursor(file(id).listFiles().orEmpty().map { it.name to it })

    override fun isChildDocument(parent: String, id: String) = true

    override fun createDocument(parent: String, mimeType: String, name: String): String {
        if (!File(root, name).createNewFile()) throw FileNotFoundException("Exists")
        return name
    }

    override fun renameDocument(id: String, name: String): String {
        if (!canRename) throw UnsupportedOperationException()
        file(id).renameTo(File(root, name))
        return name
    }

    override fun deleteDocument(id: String) {
        file(id).delete()
    }

    override fun openDocument(id: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        onOpen()
        return ParcelFileDescriptor.open(file(id), ParcelFileDescriptor.parseMode(mode))
    }

    companion object {
        const val AUTHORITY = "org.example.storage"
        const val ROOT = "root"

        fun install(root: File): StorageApp {
            val info = ProviderInfo().apply {
                authority = AUTHORITY
                exported = true
                grantUriPermissions = true
                readPermission = android.Manifest.permission.MANAGE_DOCUMENTS
                writePermission = android.Manifest.permission.MANAGE_DOCUMENTS
            }
            return Robolectric.buildContentProvider(StorageApp::class.java).create(info).get().also { it.root = root }
        }
    }
}
