package com.ta7weel.testing

import android.content.Context
import com.ta7weel.core.database.HistoryDatabase
import com.ta7weel.core.database.JobEntity
import com.ta7weel.core.database.JobProgressEntity
import com.ta7weel.core.database.OutputEntity
import com.ta7weel.core.jobs.JobSnapshot
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.JobKind
import com.ta7weel.core.model.JobState
import kotlin.math.absoluteValue

/** One job in each common state, for screenshots and for tests that need a filled history. */
class SampleJobs(arabic: Boolean = false) {
    private val start = 1_750_000_000_000

    /** The newest first, the way the job system gives them. */
    val all: List<JobSnapshot> = listOf(
        job("lecture", if (arabic) "المحاضرة 4.mkv" else "Lecture 4.mkv", FileFormat.Mkv, FileFormat.Mp4, 734_000_000)
            .running(percent = 62, speed = 12_000_000),
        job("episode", "episode-12.mp3", null, FileFormat.Mp3, 48_300_000, JobKind.Download)
            // A try that is planned for later keeps the job where it is, whatever the network of the test.
            .change {
                copy(state = JobState.Waiting, errorCode = ErrorCode.WaitingForWifi, retryAt = Long.MAX_VALUE / 2)
            },
        job("photos", "IMG_2041.HEIC", FileFormat.Heic, FileFormat.Jpeg, 4_700_000)
            .done("IMG_2041.jpg", 1_840_000, "Pictures/Ta7weel"),
        job("scan", "scan-0007.tiff", FileFormat.Tiff, FileFormat.Pdf, 22_100_000)
            .change { copy(state = JobState.Failed, errorCode = ErrorCode.DamagedFile) },
        job("voice", if (arabic) "رسالة صوتية.ogg" else "Voice note.ogg", FileFormat.Ogg, FileFormat.Mp3, 610_000)
            .done("voice.mp3", 930_000, "Music/Ta7weel")
    ).mapIndexed { index, it ->
        val at = start - index * 60_000
        it.change { copy(createdAt = at, finishedAt = at.takeIf { state in endStates }) }
    }

    /** Writes them into the app's own database. Call before the screen opens. */
    suspend fun save(context: Context) {
        val database = HistoryDatabase.open(context)
        database.jobs().insert(all.map { it.job })
        all.mapNotNull { it.progress }.forEach { database.jobs().saveProgress(it) }
        all.flatMap { it.outputs }.forEach { database.outputs().insert(it) }
        database.close()
    }

    companion object {
        /** In June 2025. */
        const val SAVED_AT = 1_750_000_000_000
        private val endStates = setOf(JobState.Done, JobState.Failed, JobState.Cancelled)

        fun job(
            id: String,
            name: String,
            source: FileFormat?,
            target: FileFormat,
            size: Long?,
            kind: JobKind = JobKind.Conversion
        ) = JobSnapshot(
            JobEntity(
                id = id,
                kind = kind,
                inputName = name,
                inputSize = size,
                sourceFormat = source,
                targetFormat = target,
                options = "{}",
                createdAt = 0
            ),
            outputs = emptyList()
        )

        fun JobSnapshot.change(change: JobEntity.() -> JobEntity) = copy(job = job.change())

        fun JobSnapshot.running(percent: Int, speed: Long?): JobSnapshot {
            val size = checkNotNull(job.inputSize)
            return change { copy(state = JobState.Running) }
                .copy(progress = JobProgressEntity(job.id, size * percent / 100, size, percent, speed, 0))
        }

        fun JobSnapshot.done(name: String, size: Long, folder: String) = change { copy(state = JobState.Done) }.copy(
            outputs = listOf(
                OutputEntity(
                    id = "${job.id}-output",
                    jobId = job.id,
                    uri = "content://media/external/file/${job.id.hashCode().absoluteValue}",
                    name = name,
                    mimeType = checkNotNull(job.targetFormat).mimeType,
                    size = size,
                    createdAt = SAVED_AT,
                    folder = folder,
                    sourceFormat = job.sourceFormat
                )
            )
        )
    }
}
