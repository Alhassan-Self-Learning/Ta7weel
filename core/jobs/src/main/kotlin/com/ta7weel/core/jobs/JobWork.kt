package com.ta7weel.core.jobs

import android.net.Uri
import com.ta7weel.core.database.JobEntity
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.files.StagingArea
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import java.io.File
import kotlin.time.Duration

/**
 * Does the work of a job. The job system decides when, for how long, and what happens to the result.
 *
 * Implementations write only to the folder of the task, and never touch shared storage, notifications or the
 * state of the job.
 */
interface JobWork {
    fun handles(job: JobEntity): Boolean

    /**
     * Returns the finished files, which have to be in [JobTask.folder].
     *
     * The folder still holds what an earlier run of the same job wrote, so work that can continue should.
     * It has to stop within two seconds of being cancelled. A [FileProblem] tells the user what went wrong,
     * and [RetryLater] asks for another try.
     */
    suspend fun run(task: JobTask): List<ProducedFile>
}

/** What one run of a job gets to work with. */
class JobTask internal constructor(
    val job: JobEntity,
    val folder: StagingArea.StagingFolder,
    /**
     * What to convert: a copy in the staging folder, or the address another app gave. A content resolver opens
     * both. Nothing for a download. Several only for a job that joins them, and then the names of the copies end
     * like their format.
     */
    val inputs: List<Uri>,
    private val onProgress: (WorkProgress) -> Unit
) {
    val input: Uri? get() = inputs.firstOrNull()

    /** Cheap enough to call for every buffer. Leave out what is not known. */
    fun report(bytesDone: Long, bytesTotal: Long? = null, percent: Int? = null) =
        onProgress(WorkProgress(bytesDone, bytesTotal, percent))
}

internal data class WorkProgress(val bytesDone: Long, val bytesTotal: Long?, private val reported: Int?) {
    val percent: Int?
        get() = (reported ?: bytesTotal?.takeIf { it > 0 }?.let { (bytesDone * 100 / it).toInt() })?.coerceIn(0, 100)
}

/** A finished file that has not been saved yet. */
data class ProducedFile(
    val file: File,
    val format: FileFormat,
    /** Added to the name in brackets. */
    val preset: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val durationMs: Long? = null
)

/** This try failed, and another one can succeed. [after] is what the other side asked for, if it did. */
class RetryLater(code: ErrorCode, message: String, val after: Duration? = null, cause: Throwable? = null) :
    FileProblem(code, message, cause)
