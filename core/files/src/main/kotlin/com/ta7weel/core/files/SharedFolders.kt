package com.ta7weel.core.files

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.MediaKind
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException

/** The media folders every app can use without a permission. Android hides a file there while it is "pending". */
internal class SharedFolders(private val resolver: ContentResolver, private val ownPackage: String) {
    private val beingWritten: MutableSet<Uri> = ConcurrentHashMap.newKeySet()

    suspend fun save(file: File, name: String, format: FileFormat, onBytes: (Long) -> Unit): PublishedFile {
        val target = Target.of(format.kind)
        val uri = createPending(target, name, format)
        var complete = false
        try {
            write(file, uri, onBytes)
            val ready = ContentValues().apply { put(MediaColumns.IS_PENDING, 0) }
            if (resolver.update(uri, ready, null, null) != 1) throw IOException("The new file has disappeared")
            complete = true
            correctType(uri, format)
            return PublishedFile(uri, finalName(uri) ?: name, file.length(), target.path.removeSuffix("/"))
        } catch (e: IOException) {
            throw cannotSave(file, e)
        } catch (e: RuntimeException) {
            // Cancellation is a RuntimeException too, and has to stay what it is.
            throw if (e is CancellationException) e else cannotSave(file, e)
        } finally {
            if (!complete) deleteQuietly(uri)
            beingWritten -= uri
        }
    }

    /**
     * Android adds a number by itself, but gives up after 32 files with the same name. Counting the files we can
     * see first avoids that. After a reinstall the older ones cannot be seen, so a refusal moves the start on.
     */
    private fun createPending(target: Target, name: String, format: FileFormat): Uri {
        val taken = ownNames(target)
        var failure: Exception? = null
        for (from in listOf(0, 33, 100, 1000, 10_000)) {
            val values = ContentValues().apply {
                put(MediaColumns.DISPLAY_NAME, SafeName.firstFree(name, from) { it.lowercase() in taken })
                put(MediaColumns.MIME_TYPE, format.mimeType)
                put(MediaColumns.RELATIVE_PATH, target.path)
                put(MediaColumns.IS_PENDING, 1)
            }
            try {
                resolver.insert(target.collection, values)?.let {
                    beingWritten += it
                    return it
                }
            } catch (e: RuntimeException) {
                failure = e
            }
        }
        throw FileProblem(ErrorCode.CannotSave, "Android refused a new file in ${target.path}", failure)
    }

    private suspend fun write(file: File, uri: Uri, onBytes: (Long) -> Unit) {
        val descriptor = resolver.openFileDescriptor(uri, "w") ?: throw IOException("The new file cannot be opened")
        descriptor.use {
            val output = FileOutputStream(it.fileDescriptor)
            val copied = file.inputStream().use { input -> input.copyAll(output, onBytes) }
            // Without this, a flat battery could leave a file that looks complete and is empty.
            it.fileDescriptor.sync()
            if (copied != file.length()) throw IOException("Copied $copied of ${file.length()} bytes")
        }
    }

    /**
     * Android 10 looks at a finished file again and calls every M4A an MP3. The label is corrected afterwards.
     * Later versions get it right, and could rename the file when its type is changed.
     */
    private fun correctType(uri: Uri, format: FileFormat) {
        if (Build.VERSION.SDK_INT != Build.VERSION_CODES.Q) return
        try {
            if (FileFormat.fromMimeType(resolver.getType(uri))?.mimeType == format.mimeType) return
            val type = ContentValues().apply { put(MediaColumns.MIME_TYPE, format.mimeType) }
            resolver.update(uri, type, null, null)
        } catch (_: RuntimeException) {
            // The file is complete and in its place. Only its label is wrong.
        }
    }

    private fun ownNames(target: Target): Set<String> = names(
        target.collection,
        "${MediaColumns.RELATIVE_PATH} = ?",
        arrayOf(target.path)
    )

    private fun names(collection: Uri, where: String, arguments: Array<String>): Set<String> = buildSet {
        resolver.query(collection, arrayOf(MediaColumns.DISPLAY_NAME), where, arguments, null)?.use {
            while (it.moveToNext()) it.getString(0)?.lowercase()?.let(::add)
        }
    }

    private fun finalName(uri: Uri): String? = try {
        resolver.query(uri, arrayOf(MediaColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    } catch (_: RuntimeException) {
        null
    }

    fun deleteQuietly(uri: Uri) {
        try {
            resolver.delete(uri, null, null)
        } catch (_: RuntimeException) {
            // An unfinished one stays hidden, and removeUnfinished tries again at the next start.
        }
    }

    /** False for a moment after the phone was restarted. Files are not gone then, only not there yet. */
    fun areThere(): Boolean = try {
        val state = Environment.getExternalStorageState()
        // Android refuses every question about storage that it does not know yet.
        ownNames(Target.Download)
        state != Environment.MEDIA_UNMOUNTED && state != Environment.MEDIA_CHECKING
    } catch (_: RuntimeException) {
        false
    }

    fun removeUnfinished() = Target.entries.map { it.collection }.toSet().forEach { collection ->
        val unfinished = buildList {
            queryPending(collection)?.use {
                while (it.moveToNext()) add(Uri.withAppendedPath(collection, it.getString(0)))
            }
        }
        unfinished.filterNot { it in beingWritten }.forEach(::deleteQuietly)
    }

    private fun queryPending(collection: Uri) = arrayOf(MediaColumns._ID).let { columns ->
        val where = "${MediaColumns.IS_PENDING} = 1 AND ${MediaColumns.OWNER_PACKAGE_NAME} = ?"
        val arguments = arrayOf(ownPackage)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val query = Bundle().apply {
                putString(ContentResolver.QUERY_ARG_SQL_SELECTION, where)
                putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arguments)
                putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
            }
            resolver.query(collection, columns, query, null)
        } else {
            @Suppress("DEPRECATION")
            resolver.query(MediaStore.setIncludePending(collection), columns, where, arguments, null)
        }
    }

    private fun cannotSave(file: File, cause: Exception): FileProblem = when {
        cause is FileProblem -> cause
        cause.isStorageFull() -> NotEnoughSpace(file.length(), 0, cause)
        else -> FileProblem(ErrorCode.CannotSave, "The file could not be saved", cause)
    }

    internal enum class Target(folder: String, val collection: Uri) {
        Pictures(
            Environment.DIRECTORY_PICTURES,
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        ),
        Movies(
            Environment.DIRECTORY_MOVIES,
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        ),
        Music(Environment.DIRECTORY_MUSIC, MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)),
        Download(
            Environment.DIRECTORY_DOWNLOADS,
            MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        )
        ;

        val path = "$folder/$APP_FOLDER/"

        companion object {
            fun of(kind: MediaKind) = when (kind) {
                MediaKind.Image -> Pictures
                MediaKind.Video -> Movies
                MediaKind.Audio -> Music
                MediaKind.Document -> Download
            }
        }
    }

    internal companion object {
        const val APP_FOLDER = "Ta7weel"
    }
}
