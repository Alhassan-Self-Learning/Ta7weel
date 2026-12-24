package com.ta7weel.testing

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import java.io.File
import java.io.FileNotFoundException
import java.util.concurrent.ConcurrentHashMap
import org.robolectric.Robolectric

/** Answers the way Android's own media storage does. Only the emulator tests prove that it really does. */
class MediaStorage : ContentProvider() {
    class Entry(var name: String, val file: File, val isOwn: Boolean = true, val isListed: Boolean = true)

    val entries: MutableMap<Long, Entry> = ConcurrentHashMap()

    /** False while the storage is not there, such as just after the phone has started. */
    var isReady = true

    /** False in the first moments after a restart of the phone, when Android has not found the storage itself yet. */
    @Volatile
    var isKnown = true

    /** Runs when the answer to a question is ready, and before it is given. */
    @Volatile
    var afterQuery: () -> Unit = {}

    private fun id(uri: Uri) = uri.lastPathSegment?.toLongOrNull()

    private fun mine(uri: Uri): Entry? {
        val entry = entries[id(uri)]
        if (entry != null && !entry.isOwn) throw SecurityException("Belongs to another app")
        return entry
    }

    override fun onCreate() = true

    override fun getType(uri: Uri) = "image/jpeg"

    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? {
        require(isKnown) { "Volume external_primary not found" }
        if (!isReady) return null
        // Everything here is complete, so there is nothing for the clean-up of half written files.
        if (s.orEmpty().contains(MediaStore.MediaColumns.IS_PENDING)) return MatrixCursor(checkNotNull(p))
        val asked = id(uri)?.let { setOf(it) }
            ?: s?.substringAfter("IN (", "")?.removeSuffix(")")?.split(',')?.mapNotNull { it.toLongOrNull() }?.toSet()
        val columns = checkNotNull(p)
        return MatrixCursor(columns).apply {
            entries.filter { (id, it) -> it.isOwn && it.isListed && (asked.isNullOrEmpty() || id in asked) }
                .forEach { (id, entry) ->
                    addRow(
                        columns.map {
                            when (it) {
                                MediaStore.MediaColumns._ID -> id
                                MediaStore.MediaColumns.DISPLAY_NAME -> entry.name
                                else -> "Pictures/Ta7weel/"
                            }
                        }
                    )
                }
        }.also { afterQuery() }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val entry = mine(uri) ?: throw FileNotFoundException()
        return ParcelFileDescriptor.open(entry.file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun insert(uri: Uri, values: ContentValues?) = null

    override fun delete(uri: Uri, s: String?, a: Array<out String>?): Int {
        val entry = mine(uri) ?: return 0
        entry.file.delete()
        entries.remove(id(uri))
        return 1
    }

    override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<out String>?): Int {
        val entry = mine(uri) ?: return 0
        entry.name = checkNotNull(values?.getAsString(MediaStore.MediaColumns.DISPLAY_NAME))
        return 1
    }

    companion object {
        fun install(): MediaStorage =
            Robolectric.buildContentProvider(MediaStorage::class.java).create(MediaStore.AUTHORITY).get()
    }
}
