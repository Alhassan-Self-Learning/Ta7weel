package com.ta7weel.core.jobs

import android.net.Uri
import com.ta7weel.core.database.JobEntity
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.files.StagingArea
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.ResultNote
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
    private val notes: TaskNotes = TaskNotes(),
    private val onProgress: (WorkProgress) -> Unit
) {
    val input: Uri? get() = inputs.firstOrNull()

    /** Cheap enough to call for every buffer. Leave out what is not known. */
    fun report(bytesDone: Long, bytesTotal: Long? = null, percent: Int? = null) =
        onProgress(WorkProgress(bytesDone, bytesTotal, percent))

    /** For a download, when it is known what the link leads to. Leave out what is not known. */
    suspend fun found(name: String? = null, size: Long? = null, format: FileFormat? = null) =
        notes.found(name, size, format)

    /** What was there from an earlier run is of no use any more, because the file has changed. */
    suspend fun startedAgain() = notes.startedAgain()
}

/** Where a task leaves what it learns about its job. */
internal class TaskNotes(
    val found: suspend (name: String?, size: Long?, format: FileFormat?) -> Unit = { _, _, _ -> },
    val startedAgain: suspend () -> Unit = {}
)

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
    val durationMs: Long? = null,
    /** What to call the file. Null means the name of the input. */
    val name: String? = null,
    /** What is not as it was asked for. */
    val note: ResultNote? = null
)

/** This try failed, and another one can succeed. */
class RetryLater(
    code: ErrorCode,
    message: String,
    /** What the other side asked for, if it did. */
    val after: Duration? = null,
    /** This try brought something new, so the ones that failed before it no longer count. */
    val gotFurther: Boolean = false,
    /** The next run goes on where this one stopped. After too many tries the job then pauses and keeps its files. */
    val canContinue: Boolean = false,
    /**
     * The connection or the other side is in trouble, and nothing is wrong with the job. That can last for hours, so a
     * download is tried for much longer before the user is asked.
     */
    val isPassing: Boolean = false,
    cause: Throwable? = null
) : FileProblem(code, message, cause)
