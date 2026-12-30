package com.ta7weel.core.jobs

import com.ta7weel.core.database.BatchEntity
import com.ta7weel.core.database.HistoryDatabase
import com.ta7weel.core.database.JobEntity
import com.ta7weel.core.database.JobProgressEntity
import com.ta7weel.core.database.OutputEntity
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.JobKind
import com.ta7weel.core.model.JobState
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlinx.coroutines.flow.Flow

/** Every change of a job's state goes through [move], and so through [transition]. */
internal class JobStore(database: HistoryDatabase, private val now: () -> Long) {
    private val jobs = database.jobs()
    private val outputs = database.outputs()

    /** Emits after every change to a job. */
    val changes: Flow<Int> = jobs.observeUnfinishedCount()

    suspend fun find(id: String): JobEntity? = jobs.find(id)

    /** What there is to do. A conversion that waits for its download is not among it. */
    suspend fun unfinished(kind: JobKind): List<JobEntity> = jobs.findReady(kind)

    /** The conversion that gets the file of this download, if there is one. */
    suspend fun followerOf(job: JobEntity): JobEntity? =
        if (job.kind == JobKind.Download) jobs.findFollower(job.id) else null

    /** A linked job as a whole, the download first. Any other job is alone. */
    suspend fun halvesOf(id: String): List<JobEntity> {
        val job = jobs.find(id) ?: return emptyList()
        val first = job.follows?.let { jobs.find(it) } ?: job
        return listOfNotNull(first, followerOf(first))
    }

    /** Tells the second half what the first one brought. */
    suspend fun setInput(job: JobEntity, name: String, size: Long, format: FileFormat) =
        jobs.setInput(job.id, name, size, format)

    suspend fun setInputUri(id: String, uri: String) = jobs.setInputUri(id, uri)

    /** Both halves run again from the beginning, as if they were new. */
    suspend fun startOver(halves: List<JobEntity>) = jobs.replace(
        halves.map {
            it.copy(
                state = JobState.Queued,
                inputUri = null,
                attempt = 0,
                errorCode = null,
                startedAt = null,
                finishedAt = null,
                retryAt = null,
                interruptions = 0,
                restarted = false
            )
        }
    )

    suspend fun clear(endedBefore: Long) = jobs.clearEnded(endedBefore)

    suspend fun delete(ids: Collection<String>) = jobs.deleteEnded(ids)

    /**
     * Returns the job as it is after the change, or null when the change is not allowed in the state the job is
     * in now. Two callers cannot both succeed with the same change.
     *
     * [countInterruption] is for an [JobEvent.Interrupt] or [JobEvent.Pause] because the app was killed.
     */
    suspend fun move(
        id: String,
        event: JobEvent,
        error: ErrorCode? = null,
        retryAt: Long? = null,
        attempt: Int? = null,
        countInterruption: Boolean = false
    ): JobEntity? {
        while (true) {
            val job = jobs.find(id) ?: return null
            val to = transition(job.state, event) ?: return null
            // The user starts it again, so earlier failures no longer count.
            val fresh = event == JobEvent.Resume || event == JobEvent.Retry
            val changed = jobs.changeState(
                id = id,
                from = job.state,
                to = to,
                error = error,
                retryAt = retryAt,
                attempt = if (fresh) 0 else attempt,
                interruptions = when {
                    fresh -> 0
                    countInterruption -> job.interruptions + 1
                    else -> null
                },
                startedAt = if (event == JobEvent.Start) now() else null,
                finishedAt = if (to.hasEnded) now() else null
            )
            // Zero means that something else changed the job in between. Its new state decides again.
            if (changed == 1) {
                if (to.hasEnded) {
                    jobs.deleteProgress(id)
                    jobs.deleteTransfer(id)
                }
                if (event == JobEvent.Retry) jobs.setRestarted(id, false)
                return jobs.find(id)
            }
        }
    }

    /**
     * For a job that was running when the app was killed. It goes back into the queue, but not for ever: a file
     * that brings the app down each time would otherwise do so again and again.
     */
    suspend fun interrupted(job: JobEntity): JobEntity? = if (job.interruptions + 1 < MAX_INTERRUPTIONS) {
        move(job.id, JobEvent.Interrupt, countInterruption = true)
    } else {
        move(job.id, JobEvent.Pause, ErrorCode.StoppedByPhone, countInterruption = true)
    }

    /** The app got real work done since it was last killed, so the times before that say nothing about this job. */
    suspend fun forgetInterruptions(id: String) = jobs.forgetInterruptions(id)

    suspend fun allowAnyNetwork(id: String) = jobs.allowAnyNetwork(id)

    fun notesOf(id: String) = TaskNotes(
        found = { name, size, format -> jobs.describe(id, name, size, format) },
        startedAgain = { jobs.setRestarted(id, true) }
    )

    /**
     * Removes what the user does not want in the history. A link that did not lead to a file stays for a day, so
     * that it can be tried again.
     */
    suspend fun forget(keepLinksFor: Duration?) {
        val ended = jobs.findEndedPrivate(failedBefore = now() - FAILED_STAYS.inWholeMilliseconds)
        ended.forEach { job ->
            // The others of its batch are still counted for the notice at the end.
            val isLast = areAtRest(job.batchId?.let { inBatch(it) }.orEmpty())
            // One half that failed can be tried again, and needs the other for that.
            val isWhole = halvesOf(job.id).all { half -> ended.any { it.id == half.id } }
            if (isLast && isWhole) jobs.erase(job)
        }
        if (keepLinksFor == null) return
        jobs.forgetLinks(
            doneBefore = now() - keepLinksFor.inWholeMilliseconds,
            otherBefore = now() - maxOf(keepLinksFor, FAILED_STAYS).inWholeMilliseconds
        )
    }

    /** Every one of a batch has ended or needs the user. */
    fun areAtRest(batch: List<JobEntity>): Boolean {
        val resting = batch.filter { it.state.hasEnded || (it.state == JobState.Paused && it.errorCode != null) }
        // A conversion cannot do anything before its download goes on.
        val held = resting.filter { it.state != JobState.Done }.map { it.id }.toSet()
        return (batch - resting.toSet()).all { it.follows in held }
    }

    suspend fun saveProgress(jobId: String, progress: WorkProgress, speed: Long?, at: Long) = jobs.saveProgress(
        JobProgressEntity(jobId, progress.bytesDone, progress.bytesTotal, progress.percent, speed, at)
    )

    suspend fun progress(jobId: String): JobProgressEntity? = jobs.findProgress(jobId)

    suspend fun add(batch: BatchEntity, all: List<JobEntity>) {
        jobs.insert(batch)
        jobs.insert(all)
    }

    suspend fun batch(id: String): BatchEntity? = jobs.findBatch(id)

    suspend fun inBatch(id: String): List<JobEntity> = jobs.findInBatch(id)

    suspend fun outputs(jobId: String): List<OutputEntity> = outputs.findFor(jobId)

    suspend fun addOutput(output: OutputEntity) = outputs.insert(output)

    suspend fun removeOutput(id: String) = outputs.delete(id)

    companion object {
        const val MAX_INTERRUPTIONS = 3
        private val FAILED_STAYS = 1.days
    }
}
