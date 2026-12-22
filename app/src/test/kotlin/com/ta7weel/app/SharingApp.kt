package com.ta7weel.app

import android.app.Activity
import android.content.ClipData
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import java.io.File
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

/** Another app that shares files. What is in them depends only on the ending of their name. */
class SharingApp : ContentProvider() {
    override fun onCreate() = true

    override fun getType(uri: Uri): String? = null

    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor =
        MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply {
            addRow(arrayOf<Any?>(uri.lastPathSegment, content(uri).size))
        }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val file = File.createTempFile("shared", null).apply { writeBytes(content(uri)) }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    private fun content(uri: Uri) = when (uri.lastPathSegment?.substringAfterLast('.')) {
        "heic" -> byteArrayOf(0, 0, 0, 24) + "ftypheic".encodeToByteArray() + ByteArray(4_700_000)
        "pdf" -> "%PDF-1.7".encodeToByteArray()
        else -> byteArrayOf(0, 1, 2, 3)
    }

    override fun insert(uri: Uri, values: ContentValues?) = null

    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0

    override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<out String>?) = 0

    companion object {
        private const val AUTHORITY = "org.example.sharing"

        fun install() {
            Robolectric.buildContentProvider(SharingApp::class.java).create(AUTHORITY)
        }

        fun files(vararg names: String): List<Uri> = names.map { Uri.parse("content://$AUTHORITY/$it") }

        val photos = files("IMG_1.heic", "IMG_2.heic", "IMG_3.heic")
    }
}

/** Android's picker has no screen in these tests. This answers in its place, as if the user chose [files]. */
fun ComponentActivity.answerPicker(files: List<Uri>): Intent {
    val asked = shadowOf(this).nextStartedActivityForResult.intent
    val answer = Intent().apply {
        clipData = ClipData.newRawUri(null, files.first()).apply {
            files.drop(1).forEach { addItem(ClipData.Item(it)) }
        }
    }
    shadowOf(this).receiveResult(asked, Activity.RESULT_OK, answer)
    return asked
}
