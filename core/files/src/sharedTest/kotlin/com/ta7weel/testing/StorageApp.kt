package com.ta7weel.testing

import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import java.io.File
import java.io.FileNotFoundException
import org.robolectric.Robolectric

/** A storage app with one folder, which really stores its files in [root]. */
class StorageApp : DocumentsProvider() {
    lateinit var root: File
    var readOnly = false
    var canRename = true
    var onOpen: () -> Unit = {}
    var onDelete: () -> Unit = {}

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
        onDelete()
        if (!file(id).delete()) throw FileNotFoundException(id)
    }

    override fun openDocument(id: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        onOpen()
        return ParcelFileDescriptor.open(file(id), ParcelFileDescriptor.parseMode(mode))
    }

    companion object {
        const val AUTHORITY = "org.example.storage"
        const val ROOT = "root"

        /** What the folder picker gives for the folder. */
        val folder: Uri get() = DocumentsContract.buildTreeDocumentUri(AUTHORITY, ROOT)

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
