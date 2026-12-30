package com.ta7weel.feature.activity

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalResources
import androidx.core.net.toUri
import com.ta7weel.core.database.JobEntity
import com.ta7weel.core.database.OutputEntity
import com.ta7weel.core.designsystem.component.Fact
import com.ta7weel.core.designsystem.component.JobRowStatus
import com.ta7weel.core.designsystem.format.ValueFormatter
import com.ta7weel.core.designsystem.format.rememberValueFormatter
import com.ta7weel.core.jobs.JobSnapshot
import com.ta7weel.core.jobs.isWaitingForNextTry
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.FolderProblem
import com.ta7weel.core.model.JobKind
import com.ta7weel.core.model.JobState
import com.ta7weel.core.model.MediaKind
import com.ta7weel.core.model.ResultNote
import com.ta7weel.core.model.SearchText
import com.ta7weel.engine.api.DownloadOptions

/** Turns the state of a job into words and actions, in the language on screen. */
internal class JobTexts(private val resources: Resources, private val format: ValueFormatter) {
    fun list(jobs: List<JobSnapshot>, view: HistoryView = HistoryView()): ActivityUiState.Ready {
        val (finished, live) = jobs.filter { it.isIn(view) }.partition { it.current.job.state in endStates }
        return ActivityUiState.Ready(
            // What runs comes first, and then in the order in which it will run.
            live = live.sortedWith(
                compareByDescending<JobSnapshot> {
                    it.current.job.state == JobState.Running || it.current.job.state == JobState.Verifying
                }
                    .thenByDescending { it.job.priority }
                    .thenBy { it.job.createdAt }
            ).map(::job),
            finished = finished.sortedByDescending { it.current.job.finishedAt ?: it.job.createdAt }.map(::job),
            // It would only be in the way of what the user is looking for.
            ready = if (view.isNarrowed) null else lastBatch(live, finished),
            view = view,
            canRetryAll = jobs.any { it.current.job.state == JobState.Failed && it.canRetry },
            canClear = jobs.any { it.current.job.state in endStates }
        )
    }

    /** Only the batch that finished last. While some of it still runs, "all" would not be true. */
    private fun lastBatch(live: List<JobSnapshot>, finished: List<JobSnapshot>): ReadyFiles? {
        val last = finished.filter { it.current.job.state == JobState.Done }
            .maxByOrNull { it.current.job.finishedAt ?: 0 }
        val batch = last?.job?.batchId ?: return null
        val files = resultsOf(finished, batch).size
        if (files < 2 || live.any { it.job.batchId == batch }) return null
        return ReadyFiles(batch, counted(R.plurals.activity_batch_ready, files))
    }

    fun job(snapshot: JobSnapshot): JobUi {
        val job = snapshot.job
        val current = snapshot.current
        val outputs = snapshot.results
        // For a linked job, what matters is what the conversion did to the file. Before it, there is only a download.
        val isDownload = current.job.kind == JobKind.Download
        val before = current.job.inputSize ?: job.inputSize
        val after = current.outputs.takeIf { it.isNotEmpty() }?.sumOf { it.size }
        val picked = DownloadOptions.fromJson(job.options)?.picked
        return JobUi(
            id = job.id,
            title = job.inputName,
            source = job.sourceFormat?.label
                ?: text(if (job.inputUri == null) R.string.activity_source_link else R.string.activity_source_file),
            target = (snapshot.next ?: snapshot).job.targetFormat?.label ?: text(R.string.activity_source_file),
            status = status(snapshot, after),
            facts = listOfNotNull(
                siteOf(job)?.let { Fact(text(R.string.activity_fact_site), it) },
                // What a licence asks to be named with the file.
                picked?.author?.let { Fact(text(R.string.activity_fact_author), "\u2068$it\u2069") },
                picked?.licence?.let { Fact(text(R.string.activity_fact_licence), "\u2068$it\u2069") },
                // Loading a file does not change it, so there is only one size.
                before?.takeIf { !isDownload || after == null }
                    ?.let { Fact(text(size(isDownload, R.string.activity_fact_original)), format.fileSize(it)) },
                after?.let { Fact(text(size(isDownload, R.string.activity_fact_result)), format.fileSize(it)) },
                outputs.firstOrNull()?.folder?.let { Fact(text(R.string.activity_fact_folder), it) }
            ),
            actions = actions(snapshot),
            note = text(R.string.activity_original_saved).takeIf { snapshot.next != null && hasOnlyOriginal(snapshot) }
                ?: outputs.firstNotNullOfOrNull { it.folderProblem }?.let(::folderProblem)
                ?: outputs.firstNotNullOfOrNull { it.note }?.let(::resultNote)
                ?: text(R.string.activity_restarted).takeIf { job.restarted }
        )
    }

    /** The conversion did not work, and the user got what had been downloaded. */
    private fun hasOnlyOriginal(snapshot: JobSnapshot) = snapshot.current !== snapshot &&
        snapshot.current.outputs.isEmpty() && snapshot.outputs.isNotEmpty()

    private fun size(isDownload: Boolean, otherwise: Int) = if (isDownload) R.string.activity_fact_size else otherwise

    private fun siteOf(job: JobEntity): String? = job.sourceLink?.let { it.toUri().host }

    private fun status(snapshot: JobSnapshot, sizeAfter: Long?): JobRowStatus {
        val (job, progress) = snapshot.current
        return when (job.state) {
            JobState.Queued -> JobRowStatus.Waiting(text(R.string.activity_queued))

            JobState.Waiting -> JobRowStatus.Waiting(waiting(job))

            JobState.Running -> JobRowStatus.Running(progress?.percent, inStep(snapshot, timeLeft(snapshot.current)))

            JobState.Verifying -> JobRowStatus.Running(null, inStep(snapshot, text(R.string.activity_verifying)))

            JobState.Paused -> JobRowStatus.Paused(
                progress?.percent ?: 0,
                job.errorCode?.let(::problem) ?: text(R.string.activity_paused)
            )

            JobState.Done -> JobRowStatus.Done(done(job.inputSize.takeIf { job.kind == JobKind.Conversion }, sizeAfter))

            JobState.Failed -> JobRowStatus.Failed(problem(job.errorCode ?: ErrorCode.Unknown, job.sourceFormat))

            JobState.Cancelled -> JobRowStatus.Cancelled(text(R.string.activity_cancelled))
        }
    }

    /** The bar of a linked job fills twice. Without a word about it, that looks like a fault. */
    private fun inStep(snapshot: JobSnapshot, detail: String): String {
        if (snapshot.next == null) return detail
        val step = if (snapshot.current === snapshot) 1 else 2
        return resources.getString(R.string.activity_step, format.count(step), format.count(2), detail)
    }

    private fun timeLeft(snapshot: JobSnapshot): String {
        val progress = snapshot.progress
        val total = progress?.bytesTotal
        val speed = progress?.bytesPerSecond ?: 0
        if (total == null || speed <= 0) return text(R.string.activity_working)
        val seconds = (total - progress.bytesDone).coerceAtLeast(0) / speed
        // Rounded up, because a promise that is too short annoys more.
        val minutes = ((seconds + 59) / 60).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val hours = (minutes + 30) / 60
        return when {
            seconds < 60 -> text(R.string.activity_left_moment)
            minutes < 90 -> counted(R.plurals.activity_left_minutes, minutes)
            hours <= LONGEST_GUESS_HOURS -> counted(R.plurals.activity_left_hours, hours)
            else -> text(R.string.activity_working)
        }
    }

    private fun done(before: Long?, after: Long?): String {
        if (before == null || after == null || before == 0L) return text(R.string.activity_done)
        val smaller = ((before - after) * 100 / before).toInt()
        return if (smaller > 0) {
            resources.getString(R.string.activity_done_smaller, format.percent(smaller))
        } else {
            text(R.string.activity_done)
        }
    }

    private fun waiting(job: JobEntity): String = when (job.errorCode) {
        ErrorCode.WaitingForWifi -> text(R.string.activity_waiting_wifi)

        ErrorCode.NoConnection -> text(R.string.activity_waiting_connection)

        ErrorCode.TooHot -> text(R.string.activity_waiting_heat)

        null -> text(R.string.activity_queued)

        // "Soon" is no answer any more to somebody who has been looking at it for minutes.
        else -> text(
            if (job.attempt < SEVERAL_TRIES) R.string.activity_waiting_retry else R.string.activity_waiting_long
        )
    }

    /** Why a job stopped. One sentence for every reason there is, and for Office files where a PDF is another matter. */
    fun problem(code: ErrorCode, source: FileFormat? = null): String = text(
        when (code) {
            ErrorCode.NoConnection -> R.string.activity_problem_connection

            ErrorCode.WaitingForWifi -> R.string.activity_waiting_wifi

            ErrorCode.LinkExpired -> R.string.activity_problem_link

            ErrorCode.SignInNeeded -> R.string.activity_problem_sign_in

            ErrorCode.RestrictedPlatform -> R.string.activity_problem_platform

            ErrorCode.ProtectedStream -> R.string.activity_problem_protected

            ErrorCode.NotEnoughSpace -> R.string.activity_problem_space

            ErrorCode.UnsupportedFormat -> R.string.activity_problem_format

            ErrorCode.DamagedFile -> R.string.activity_failed_damaged

            ErrorCode.StoppedByPhone -> R.string.activity_problem_stopped

            ErrorCode.InputUnreadable -> R.string.activity_problem_input

            ErrorCode.CannotSave -> R.string.activity_problem_save

            ErrorCode.TooHot -> R.string.activity_waiting_heat

            ErrorCode.TimeLimit -> R.string.activity_problem_limit

            ErrorCode.TooLarge -> R.string.activity_problem_large

            ErrorCode.ServerProblem -> R.string.activity_problem_server

            ErrorCode.PrivateAddress -> R.string.activity_problem_private

            ErrorCode.InsecureLink -> R.string.activity_problem_insecure

            ErrorCode.NotAFile -> R.string.activity_problem_page

            ErrorCode.UnsafeFile -> R.string.activity_problem_unsafe

            ErrorCode.LiveStream -> R.string.activity_problem_live

            ErrorCode.PasswordNeeded -> if (source in FileFormat.office) {
                R.string.activity_problem_password_office
            } else {
                R.string.activity_problem_password
            }

            ErrorCode.NotAllowed -> R.string.activity_problem_not_allowed

            ErrorCode.NoText -> if (source in FileFormat.office) {
                R.string.activity_problem_no_text_office
            } else {
                R.string.activity_problem_no_text
            }

            ErrorCode.NoSound -> R.string.activity_problem_no_sound

            ErrorCode.Unknown -> R.string.activity_problem_unknown
        }
    )

    fun resultNote(note: ResultNote): String = text(
        when (note) {
            ResultNote.SavedAsH264 -> R.string.activity_note_h264
            ResultNote.StandardColors -> R.string.activity_note_colors
            ResultNote.SmallerPicture -> R.string.activity_note_smaller
        }
    )

    private fun folderProblem(problem: FolderProblem): String = text(
        when (problem) {
            FolderProblem.AccessLost -> R.string.activity_folder_access
            FolderProblem.NotFound -> R.string.activity_folder_missing
            FolderProblem.ReadOnly -> R.string.activity_folder_read_only
            FolderProblem.Full -> R.string.activity_folder_full
            FolderProblem.CannotWrite -> R.string.activity_folder_failed
        }
    )

    private fun actions(snapshot: JobSnapshot): List<JobAction> {
        val job = snapshot.current.job
        return when (job.state) {
            JobState.Waiting -> when {
                job.errorCode == ErrorCode.WaitingForWifi ->
                    listOf(JobAction.UseMobileData, JobAction.Pause, JobAction.Cancel)

                job.isWaitingForNextTry -> listOf(JobAction.TryNow, JobAction.Pause, JobAction.Cancel)

                else -> listOf(JobAction.Cancel, JobAction.Pause)
            }

            JobState.Queued, JobState.Running, JobState.Verifying -> listOf(JobAction.Cancel, JobAction.Pause)

            JobState.Paused -> if (job.errorCode == ErrorCode.StoppedByPhone) {
                listOf(JobAction.Resume, JobAction.Help, JobAction.Cancel)
            } else {
                listOf(JobAction.Resume, JobAction.Cancel)
            }

            JobState.Done, JobState.Failed, JobState.Cancelled -> buildList {
                if (snapshot.canRetry) add(JobAction.Retry)
                if (snapshot.results.isNotEmpty()) {
                    add(JobAction.Share)
                    add(JobAction.Open)
                }
                val isUsable = job.targetFormat?.kind in convertible || job.targetFormat == FileFormat.Pdf
                if (job.state == JobState.Done && job.kind == JobKind.Conversion && isUsable &&
                    snapshot.results.isNotEmpty()
                ) {
                    add(JobAction.ConvertAgain)
                }
                add(JobAction.Delete)
            }
        }
    }

    private fun text(id: Int): String = resources.getString(id)

    private fun counted(plural: Int, count: Int) = resources.getQuantityString(plural, count, format.count(count))

    private companion object {
        /** What Ta7weel makes and can read again. */
        val convertible = setOf(MediaKind.Image, MediaKind.Video, MediaKind.Audio)

        const val LONGEST_GUESS_HOURS = 24
        const val SEVERAL_TRIES = 4
        val endStates = setOf(JobState.Done, JobState.Failed, JobState.Cancelled)
    }
}

/** What there is to share. When a conversion failed after its download, that is the original. */
internal val JobSnapshot.results: List<OutputEntity> get() = current.outputs.ifEmpty { outputs }

/** The files that a batch made and that are still in the history. */
internal fun resultsOf(jobs: List<JobSnapshot>, batchId: String): List<OutputEntity> =
    jobs.filter { it.job.batchId == batchId && it.current.job.state == JobState.Done }.flatMap { it.results }

/** Searches the names from before and after the conversion, in any spelling. */
internal fun JobSnapshot.isIn(view: HistoryView): Boolean {
    val kinds = listOfNotNull(job.kind, next?.job?.kind)
    val fits = when (view.filter) {
        HistoryFilter.All -> true
        HistoryFilter.Conversions -> JobKind.Conversion in kinds
        HistoryFilter.Downloads -> JobKind.Download in kinds
        HistoryFilter.Failed -> current.job.state == JobState.Failed
    }
    val text = SearchText.normalize(view.search.orEmpty())
    if (!fits || text.isEmpty()) return fits
    return (listOf(job.searchName) + (outputs + current.outputs).map { it.searchName }).any { text in it }
}

@Composable
internal fun rememberJobTexts(): JobTexts {
    val resources = LocalResources.current
    val format = rememberValueFormatter()
    return remember(resources, format) { JobTexts(resources, format) }
}
