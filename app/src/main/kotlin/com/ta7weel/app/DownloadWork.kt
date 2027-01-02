package com.ta7weel.app

import com.ta7weel.core.database.JobDao
import com.ta7weel.core.database.JobEntity
import com.ta7weel.core.database.TransferEntity
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.files.SafeName
import com.ta7weel.core.files.StagingArea
import com.ta7weel.core.jobs.JobTask
import com.ta7weel.core.jobs.JobWork
import com.ta7weel.core.jobs.ProducedFile
import com.ta7weel.core.jobs.RetryLater
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.network.WebProblem
import com.ta7weel.core.settings.SettingsStore
import com.ta7weel.engine.api.DownloadOptions
import com.ta7weel.engine.download.DownloadListener
import com.ta7weel.engine.download.DownloadRequest
import com.ta7weel.engine.download.Downloaded
import com.ta7weel.engine.download.FileTransfer
import com.ta7weel.engine.download.ResumeMemory
import com.ta7weel.engine.download.ResumePoint
import com.ta7weel.engine.download.StreamDownload
import com.ta7weel.source.api.Link
import com.ta7weel.source.api.LinkClassifier
import com.ta7weel.source.api.LinkRoute
import com.ta7weel.source.api.RemoteItem
import com.ta7weel.source.api.Resolution
import com.ta7weel.source.api.SourceResolver
import com.ta7weel.source.social.PostChoice
import java.io.File
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/** Connects a download job with the sources and the engine. The module map keeps those from knowing each other. */
internal class DownloadWork(
    private val classifier: () -> LinkClassifier,
    /** For a link that was handed over as it is. A file from a post was found before the job began. */
    private val direct: SourceResolver,
    private val files: FileTransfer,
    private val streams: StreamDownload,
    private val posts: PostDownload,
    private val jobs: JobDao,
    private val staging: StagingArea,
    private val settings: SettingsStore
) : JobWork {
    override fun handles(job: JobEntity) = DownloadOptions.fromJson(job.options) != null

    override suspend fun run(task: JobTask): List<ProducedFile> {
        val job = task.job
        // The link is gone when the user lets Ta7weel forget it.
        val link = job.sourceLink?.let(Link::parse) ?: throw FileProblem(ErrorCode.LinkExpired, "There is no link")
        val options = DownloadOptions.fromJson(job.options) ?: DownloadOptions()
        val allowHttp = options.allowHttp
        val progress = Progress(task, jobs.findProgress(job.id)?.bytesDone ?: 0)
        val folder = task.folder.directory
        try {
            val begun = streams.begun(folder)
            val isKnown = options.picked != null || begun != null || files.hasBegun(folder)
            requireAllowed(link)
            options.picked?.choice?.let { text ->
                val choice = PostChoice.parse(text) ?: throw FileProblem(ErrorCode.Unknown, "Not a choice")
                return listOf(produced(posts.run(link, choice, folder, progress), job.inputName))
            }
            val name = if (isKnown) job.inputName else find(link, allowHttp, task)
            val request = DownloadRequest(
                address = link.address,
                allowHttp = allowHttp,
                name = name,
                folder = folder,
                freeBytes = staging::freeBytes,
                // A folder the user picked can be on a memory card.
                isCopiedLater = settings.settings.first().saveFolder == null,
                referer = options.referer,
                side = options.side
            )
            val kind =
                begun
                    ?: when (
                        val found = steadily(progress::gained, { !progress.startsOver }) {
                            files.run(request, Memory(job.id, folder), progress)
                        }
                    ) {
                        is Downloaded.AFile -> return listOf(produced(found, name))
                        is Downloaded.AStream -> found.kind
                    }
            return listOf(produced(steadily(progress::gained) { streams.run(kind, request, progress) }, name))
        } catch (e: WebProblem) {
            val isStream = streams.begun(folder) != null
            // The program for posts looks for the beginning of its files by itself.
            val isPost = options.picked?.choice != null
            throw jobProblem(
                e,
                progress.gained,
                canContinue = files.hasBegun(folder) || isStream || isPost,
                hasBegun = files.hasBegun(folder) || isStream,
                // Only of one plain file is it certain that less than before is the same again.
                startsOver = progress.startsOver && !isStream && !isPost
            )
        }
    }

    private fun requireAllowed(link: Link) = when (val route = classifier().classify(link)) {
        is LinkRoute.HandOff -> throw FileProblem(ErrorCode.RestrictedPlatform, "The site allows no downloads")

        LinkRoute.PrivateNetwork -> throw FileProblem(ErrorCode.PrivateAddress, "A private address")

        is LinkRoute.Open -> if (classifier().openPlatform(route.platform.id)?.isOn != true) {
            throw FileProblem(ErrorCode.RestrictedPlatform, "The platform is switched off")
        } else {
            Unit
        }

        LinkRoute.Direct -> Unit
    }

    private suspend fun find(link: Link, allowHttp: Boolean, task: JobTask): String {
        val item: RemoteItem = when (val answer = direct.resolve(link, allowHttp)) {
            is Resolution.Items -> answer.items.first()
            is Resolution.NeedsHandOff -> throw FileProblem(ErrorCode.RestrictedPlatform, "Leads to another site")
            is Resolution.Unsupported -> throw FileProblem(answer.reason, "Refused by its headers")
            is Resolution.Refused, Resolution.NotHere -> throw FileProblem(ErrorCode.LinkExpired, "Nothing there")
        }
        val name = downloadName(item.name, task.job.inputName)
        task.found(name = name, size = item.size, format = FileFormat.fromName(name))
        return name
    }

    private fun produced(file: Downloaded.AFile, name: String) =
        ProducedFile(file.file, file.format, durationMs = file.durationMs, name = name)

    private inner class Memory(private val jobId: String, private val folder: File) : ResumeMemory {
        override suspend fun load() = jobs.findTransfer(jobId)?.let {
            ResumePoint(it.eTag, it.lastModified, it.resolvedAddress)
        }

        override suspend fun save(point: ResumePoint) =
            jobs.saveTransfer(TransferEntity(jobId, folder.path, point.eTag, point.lastModified, point.address))
    }

    private class Progress(
        private val task: JobTask,
        /** How far an earlier run got. */
        before: Long
    ) : DownloadListener {
        private val distance = Distance(before)
        val gained: Long get() = distance.gained
        val startsOver: Boolean get() = distance.startsOver

        override fun onProgress(bytesDone: Long, bytesTotal: Long?, percent: Int?) {
            distance.reached(bytesDone)
            task.report(bytesDone, bytesTotal, percent)
        }

        override suspend fun onFound(size: Long?, format: FileFormat?) = task.found(size = size, format = format)

        override suspend fun onChanged() = task.startedAgain()
    }
}

/** How far a run gets, when an earlier one had [before]. */
internal class Distance(private val before: Long) {
    private var first: Long? = null
    private var most = 0L

    /** Bytes that no run had before this one. Loading the same beginning again and again is no progress. */
    val gained: Long get() = (most - maxOf(first ?: most, before)).coerceAtLeast(0)

    /** The server sends what was there already. Patience would then only use up the user's mobile data. */
    var startsOver = false
        private set

    fun reached(bytes: Long) {
        if (first == null) first = bytes
        if (bytes + REAL_PROGRESS_BYTES <= maxOf(most, before)) startsOver = true
        most = maxOf(most, bytes)
    }
}

/**
 * Picks up a broken connection at once, because most of them work again a second later. Each piece that arrives
 * gives [load] new tries, and [gained] says how much that is by now. Without any, the job system takes over, and
 * waits longer each time. It also does when nothing [isWorthwhile] any more.
 */
internal suspend fun <T> steadily(
    gained: () -> Long,
    isWorthwhile: () -> Boolean = { true },
    load: suspend () -> T
): T {
    var had = gained()
    var inVain = 0
    while (true) {
        try {
            return load()
        } catch (e: WebProblem) {
            if (!e.isPassing || e.retryAfter != null || !isWorthwhile()) throw e
            inVain = if (gained() - had >= ONE_PIECE_BYTES) 0 else inVain + 1
            had = gained()
            if (inVain > QUICK_TRIES) throw e
            delay(1.seconds * (1 shl inVain))
        }
    }
}

private const val ONE_PIECE_BYTES = 64L * 1024
private const val QUICK_TRIES = 2

/** A server that sends a few bytes and breaks off, again and again, still gets left alone after some tries. */
private const val REAL_PROGRESS_BYTES = 1L * 1024 * 1024

internal fun jobProblem(
    problem: WebProblem,
    gained: Long,
    canContinue: Boolean,
    /** The file was fine until now, so trouble of the server is no reason to give up on it. */
    hasBegun: Boolean = false,
    startsOver: Boolean = false
): FileProblem = if (problem.canRetry) {
    RetryLater(
        code = problem.code,
        message = problem.message.orEmpty(),
        after = problem.retryAfter,
        gotFurther = gained >= REAL_PROGRESS_BYTES,
        canContinue = canContinue,
        isPassing = !startsOver && (problem.isPassing || (hasBegun && problem.code == ErrorCode.ServerProblem)),
        cause = problem
    )
} else {
    FileProblem(problem.code, problem.message.orEmpty(), problem)
}

private val scriptEnding = Regex("\\.(php\\d?|aspx?|jsp|cgi)$", RegexOption.IGNORE_CASE)

/** Prefers what the server says. An address such as `get.php` says something about the server, not the file. */
internal fun downloadName(offered: String?, known: String): String =
    SafeName.clean((offered ?: known).replace(scriptEnding, ""))
