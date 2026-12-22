package com.ta7weel.core.files

import android.content.Context
import com.ta7weel.core.model.FileFormat
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Private folders for unfinished work, one for each job.
 *
 * There is no fixed limit on size, because a long video can need many gigabytes. The limit is what the phone
 * has free, less [RESERVE_BYTES], so that Ta7weel never fills the phone.
 */
class StagingArea(
    private val root: File,
    private val usableSpace: () -> Long,
    private val now: () -> Long,
    private val io: CoroutineDispatcher
) {
    constructor(context: Context) : this(
        root = File(context.filesDir, FOLDER),
        // The folder itself may not exist yet, and then its free space would be reported as zero.
        usableSpace = context.filesDir::getUsableSpace,
        now = System::currentTimeMillis,
        io = Dispatchers.IO
    )

    /** What a job may still write. */
    fun freeBytes(): Long = (usableSpace() - RESERVE_BYTES).coerceAtLeast(0)

    /** Call before starting work whose size is known. */
    fun requireRoomFor(bytes: Long) {
        val free = freeBytes()
        if (bytes > free) throw NotEnoughSpace(bytes, free)
    }

    /** The folder of one job, created if needed. */
    fun folder(jobId: String): StagingFolder {
        val folder = folderFile(jobId)
        if (!folder.isDirectory && !folder.mkdirs() && !folder.isDirectory) {
            throw IOException("Cannot create the staging folder of job $jobId")
        }
        return StagingFolder(folder)
    }

    /** True when a job has left something here, such as the first half of its work. */
    fun hasFiles(jobId: String): Boolean = folderFile(jobId).walkBottomUp().any { it.isFile }

    /** Call when a job ends, however it ended. */
    fun delete(jobId: String) {
        folderFile(jobId).deleteRecursively()
    }

    /** Deletes what crashed or forgotten jobs left behind. Work that is still being written to stays. */
    suspend fun deleteOlderThan(age: Duration = MAX_AGE): Int = withContext(io) {
        val limit = now() - age.inWholeMilliseconds
        root.listFiles().orEmpty().count { folder ->
            folder.walkTopDown().maxOf { it.lastModified() } < limit && folder.deleteRecursively()
        }
    }

    private fun folderFile(jobId: String): File {
        require(jobIdPattern.matches(jobId)) { "Not a job id" }
        return File(root, jobId)
    }

    inner class StagingFolder internal constructor(val directory: File) {
        /** A new, empty file with a made-up name. The name the user sees is added when it is published. */
        fun newFile(format: FileFormat?): File =
            File(directory, "${UUID.randomUUID()}.${format?.extension ?: "bin"}").apply { createNewFile() }

        /** Copies an input here while it can still be read. Leaves nothing behind when it fails. */
        suspend fun copyIn(input: InputFile, onBytes: (Long) -> Unit = {}): File = withContext(io) {
            input.size?.let(::requireRoomFor)
            val file = newFile(input.format)
            try {
                input.open().use { copyWithinLimit(it, file, onBytes) }
                file
            } catch (e: Throwable) {
                file.delete()
                throw e
            }
        }

        /** The size an app reports can be wrong, so the free space is checked during the copy as well. */
        private suspend fun copyWithinLimit(stream: InputStream, file: File, onBytes: (Long) -> Unit) {
            var checkedAt = 0L
            try {
                file.outputStream().use { output ->
                    stream.copyAll(output) { total ->
                        if (total - checkedAt >= CHECK_EVERY_BYTES) {
                            checkedAt = total
                            if (freeBytes() == 0L) throw NotEnoughSpace(total, 0)
                        }
                        onBytes(total)
                    }
                }
            } catch (e: IOException) {
                throw when {
                    e is FileProblem -> e
                    e.isStorageFull() -> NotEnoughSpace(file.length(), 0, e)
                    else -> unreadable(e)
                }
            }
        }
    }

    companion object {
        const val RESERVE_BYTES = 200L * 1024 * 1024
        val MAX_AGE = 7.days

        /** Inside the app's private files. Never backed up. */
        const val FOLDER = "staging"
        private const val CHECK_EVERY_BYTES = 4L * 1024 * 1024
        private val jobIdPattern = Regex("[A-Za-z0-9-]{1,64}")
    }
}
