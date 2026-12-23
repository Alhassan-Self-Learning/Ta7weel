package com.ta7weel.core.files

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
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
