package com.ta7weel.core.files

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A file that another app shared or the user picked. */
class InputFile internal constructor(
    val uri: Uri,
    /** Cleaned, so it is safe to show and to build the name of the result from. */
    val name: String,
    /** What the other app says. Null when it does not know. */
    val size: Long?,
    /** Decided by the content. Null when Ta7weel does not know this kind of file. */
    val format: FileFormat?,
    private val opener: () -> InputStream
) {
    /** Reads from the start, every time it is called. Throws [FileProblem] when the file is gone. */
    fun open(): InputStream = opener()
}

/** Reads what other apps hand over. Nothing they say about a file is trusted, apart from its content. */
class InputReader(context: Context, private val io: CoroutineDispatcher = Dispatchers.IO) {
    private val resolver = context.contentResolver
    private val ownPackage = context.packageName

    /** Throws [FileProblem] when the file cannot be read, or when Ta7weel should not read it. */
    suspend fun read(uri: Uri): InputFile = withContext(io) {
        refuseUnsafe(uri)
        val (reportedName, reportedSize) = describe(uri)
        val name = SafeName.clean(reportedName)
        val reportedType = attempt { resolver.getType(uri) }
        InputFile(
            uri = uri,
            name = name,
            size = reportedSize,
            format = FormatDetector.detect(name, reportedType) { openStream(uri) },
            opener = { openStream(uri) }
        )
    }

    /** False when the file is gone or its permission has ended. A long job asks before it starts again. */
    suspend fun canRead(uri: Uri): Boolean = withContext(io) {
        try {
            refuseUnsafe(uri)
            openStream(uri).close()
            true
        } catch (_: IOException) {
            false
        }
    }

    /** Another app could name one of Ta7weel's private files, to have it converted and saved in public. */
    private fun refuseUnsafe(uri: Uri) {
        val authority = uri.authority.orEmpty().substringAfterLast('@')
        val own = authority == ownPackage || authority.startsWith("$ownPackage.")
        if (uri.scheme != ContentResolver.SCHEME_CONTENT || own) {
            throw FileProblem(ErrorCode.InputUnreadable, "Refused an address of type ${uri.scheme}")
        }
    }

    private fun describe(uri: Uri): Pair<String?, Long?> {
        val columns = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        return attempt {
            resolver.query(uri, columns, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val name = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val size = cursor.getColumnIndex(OpenableColumns.SIZE)
                Pair(
                    if (name < 0) null else cursor.getString(name),
                    if (size < 0 || cursor.isNull(size)) null else cursor.getLong(size).takeIf { it >= 0 }
                )
            }
        } ?: Pair(null, null)
    }

    private fun openStream(uri: Uri): InputStream = attempt { resolver.openInputStream(uri) } ?: throw unreadable(null)

    /** The other app's code runs behind these calls and can fail in any way it likes. */
    private fun <T> attempt(call: () -> T): T = try {
        call()
    } catch (e: IOException) {
        throw unreadable(e)
    } catch (e: RuntimeException) {
        throw unreadable(e)
    }
}

internal fun unreadable(cause: Throwable?) = FileProblem(ErrorCode.InputUnreadable, "The file cannot be read", cause)
