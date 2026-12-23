package com.ta7weel.core.jobs

import android.app.ActivityManager
import android.app.Notification
import android.content.Context
import android.net.Uri
import android.util.Log
import com.ta7weel.core.database.BatchEntity
import com.ta7weel.core.database.HistoryDatabase
import com.ta7weel.core.database.JobEntity
import com.ta7weel.core.database.JobProgressEntity
import com.ta7weel.core.database.OutputEntity
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.files.FinishedFile
import com.ta7weel.core.files.InputFile
import com.ta7weel.core.files.InputReader
import com.ta7weel.core.files.PublishedFile
import com.ta7weel.core.files.Publisher
import com.ta7weel.core.files.StagingArea
import com.ta7weel.core.jobs.background.AndroidHosts
import com.ta7weel.core.jobs.background.Hosts
import com.ta7weel.core.jobs.notice.JobNotices
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.JobKind
import com.ta7weel.core.model.JobState
import java.io.InputStream
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Everything there is to show about one job. */
data class JobSnapshot(val job: JobEntity, val progress: JobProgressEntity? = null, val outputs: List<OutputEntity>)

/**
 * The only way work starts, stops or reports progress.
 *
 * The database is the truth about every job. Whatever Android does to the app, the next start finds the jobs
 * there and goes on. Create one for the whole app, and call [start] once.
 */
class JobSystem internal constructor(
    database: HistoryDatabase,
    private val staging: StagingArea,
    works: Set<JobWork>,
    private val environment: JobEnvironment,
    publisher: PublisherAccess,
    private val canRead: suspend (String) -> Boolean,
    conditions: Flow<Conditions>,
    private val hosts: Hosts,
    private val notices: JobNotices,
    private val stops: StopHistory,
    private val now: () -> Long,
    private val scope: CoroutineScope,
    lowMemory: Boolean = false,
    timing: Timing = Timing()
) {
    private val dao = database.jobs()
    private val store = JobStore(database, now)
    private val removeUnfinished = publisher.removeUnfinished
    private val copies = InputCopies(staging, scope)

    /** What the phone allows now. Watched only while someone listens. */
    val conditions: SharedFlow<Conditions> =
        conditions.shareIn(scope, SharingStarted.WhileSubscribed(5_000, replayExpirationMillis = 0), replay = 1)

    private val runners = JobKind.entries.associateWith { kind ->
        QueueRunner(
            kind,
            RunnerParts(
                store = store,
                works = works,
                staging = staging,
                results = ResultStore(store, publisher.publish, publisher.remove, now),
                copies = copies,
                findInputs = ::findInputs,
                conditions = this.conditions,
                settings = environment.settings,
                lowMemory = lowMemory,
                now = now,
                timing = timing,
                scope = scope,
                onSettled = ::onSettled
            )
        )
    }

    /** All jobs, the newest first. */
    val jobs: Flow<List<JobSnapshot>> = combine(
        dao.observeAllWithOutputs(),
        dao.observeAllProgress()
    ) { jobs, progress ->
        val progressOf = progress.associateBy { it.jobId }
        jobs.map { JobSnapshot(it.job, progressOf[it.job.id], it.outputs.sortedBy(OutputEntity::createdAt)) }
    }.conflate()

    /** True when the phone stopped a job and the user has not been told yet what helps. */
    val needsBackgroundHelp: StateFlow<Boolean> = stops.needsExplaining

    /** True when the phone has stopped a job at least once. */
    val hasBeenStopped: Boolean get() = stops.hasStoppedBefore

    fun backgroundHelpSeen() = stops.explained()

    private val recovery: Deferred<Unit> by lazy { scope.async { recover() } }

    /** Call when the app's process starts, whatever started it. */
    fun start() {
        recovery.start()
    }

    /** Puts jobs that were running when the process ended back in order. Nothing runs before this is done. */
    private suspend fun recover() {
        dao.findUnfinished().filter { it.state.isActive }.forEach { job ->
            stops.record(lastSeen = store.progress(job.id)?.updatedAt ?: job.startedAt ?: job.createdAt)
            val settled = if (!hasInput(job)) {
                store.move(job.id, JobEvent.Pause, ErrorCode.InputUnreadable, countInterruption = true)
            } else {
                store.interrupted(job)
            }
            if (settled?.state == JobState.Paused) onSettled(settled)
        }
        scope.launch {
            try {
                removeUnfinished(environment.settings.first().saveFolder)
            } catch (e: RuntimeException) {
                // Just after a restart, the shared storage may not be there yet. The next start tries again.
                Log.w("Ta7weelJobs", "Unfinished files could not be removed: ${e.javaClass.name}")
            }
            hosts.cleanUpRegularly()
            JobKind.entries.forEach { ensureRunning(it) }
            // Now, and whenever the user chooses another time.
            environment.settings.map { it.keepLinksFor }.distinctUntilChanged().collect { forget() }
        }
    }

    private suspend fun findInputs(job: JobEntity): List<Uri> {
        val address = job.inputUri ?: return emptyList()
        val copies = staging.inputsOf(job.id)
        val expected = SeveralInputs.countIn(address)
        // Several inputs have no address to fall back on. A result without some of them would be wrong.
        if (copies.isNotEmpty() && copies.size == (expected ?: 1)) return copies.map(Uri::fromFile)
        if (expected != null || !canRead(address)) throw FileProblem(ErrorCode.InputUnreadable, "The input is gone")
        return listOf(Uri.parse(address))
    }

    private suspend fun hasInput(job: JobEntity): Boolean = try {
        findInputs(job)
        true
    } catch (_: FileProblem) {
        false
    }

    /**
     * Adds jobs that belong together, such as files that were shared at once. Returns the id of the batch.
     *
     * When it returns, the screen that received the files may close. Closing it earlier does not undo anything.
     */
    suspend fun submit(title: String, newJobs: List<NewJob>): String = scope.async { add(title, newJobs) }.await()

    private suspend fun add(title: String, newJobs: List<NewJob>): String {
        recovery.await()
        val batch = BatchEntity(UUID.randomUUID().toString(), title, now())
        val created = newJobs.mapIndexed { index, job ->
            JobEntity(
                id = UUID.randomUUID().toString(),
                batchId = batch.id,
                kind = job.kind,
                priority = job.priority,
                inputUri = addressOf(job),
                inputName = job.inputName,
                sourceLink = job.sourceLink,
                options = job.options,
                // Keeps the order they were given in.
                createdAt = batch.createdAt + index,
                inputSize = job.inputSize,
                sourceFormat = job.sourceFormat,
                targetFormat = job.targetFormat,
                isPrivate = job.isPrivate
            )
        }
        created.zip(newJobs).forEach { (job, new) -> startCopy(job.id, listOfNotNull(new.copyOf) + new.joined) }
        store.add(batch, created)
        created.map { it.kind }.distinct().forEach { ensureRunning(it) }
        return batch.id
    }

    private fun addressOf(job: NewJob): String? = when {
        job.joined.isNotEmpty() -> SeveralInputs.address(job.joined.size + 1)
        else -> (job.inputUri ?: job.copyOf?.uri)?.toString()
    }

    private suspend fun startCopy(jobId: String, inputs: List<InputFile>) {
        if (inputs.isEmpty()) return
        val streams = mutableListOf<InputStream>()
        try {
            withContext(Dispatchers.IO) { inputs.forEach { streams += it.open() } }
        } catch (_: FileProblem) {
            // The job finds out by itself, and tells the user.
            streams.forEach { it.close() }
            return
        }
        copies.start(jobId, inputs.zip(streams))
    }

    suspend fun pause(id: String) {
        change(id, JobEvent.Pause) { runners.getValue(it.kind).stopWorker(id) }
    }

    suspend fun resume(id: String) {
        change(id, JobEvent.Resume) { ensureRunning(it.kind) }
    }

    /** Starts a failed or cancelled job again from the beginning. */
    suspend fun retry(id: String) {
        change(id, JobEvent.Retry) { ensureRunning(it.kind) }
    }

    /** Returns when the work has stopped and its unfinished files are gone. */
    suspend fun cancel(id: String) {
        change(id, JobEvent.Cancel) {
            runners.getValue(it.kind).stopWorker(id)
            copies.cancel(id)
            staging.delete(id)
            onSettled(it)
        }
    }

    suspend fun cancelAll(kind: JobKind) {
        recovery.await()
        store.unfinished(kind).filter { it.state != JobState.Paused }.forEach { cancel(it.id) }
    }

    /** Lets one download use mobile data although the setting says Wi-Fi only. */
    suspend fun useAnyNetwork(id: String) {
        recovery.await()
        store.allowAnyNetwork(id)
        store.find(id)?.let { ensureRunning(it.kind) }
    }

    private suspend fun change(id: String, event: JobEvent, then: suspend (JobEntity) -> Unit) {
        recovery.await()
        store.move(id, event)?.let { then(it) }
    }

    /** Call when the app comes to the front. Android then gives new background time, and allows new transfers. */
    fun onAppVisible() {
        scope.launch {
            recovery.await()
            dao.findUnfinished()
                .filter { it.state == JobState.Paused && it.errorCode == ErrorCode.TimeLimit }
                .forEach { store.move(it.id, JobEvent.Resume) }
            notices.hideTimeLimit()
            JobKind.entries.forEach { ensureRunning(it) }
        }
    }

    private suspend fun ensureRunning(kind: JobKind) {
        val runner = runners.getValue(kind)
        if (!runner.isOpen()) runner.plan()?.let { hosts.schedule(kind, it) }
    }

    /**
     * Runs jobs of [kind] until nothing is left to do now, and arranges for the rest. Returns what is still
     * waiting. For the hosts only.
     */
    internal suspend fun host(kind: JobKind, onStop: () -> HostStop): NextRun? {
        recovery.await()
        return runners.getValue(kind).work(onStop)
    }

    internal suspend fun isRunning(kind: JobKind): Boolean = runners.getValue(kind).isOpen()

    internal fun planNext(kind: JobKind, next: NextRun?) {
        if (next == null) hosts.allDone(kind) else hosts.schedule(kind, next)
    }

    internal fun firstNotice(kind: JobKind): Notification = notices.progress(kind, emptyList())

    /** What the notification of a running queue shows, at most once a second. */
    internal fun progressNotices(kind: JobKind): Flow<Notification> = jobs
        .map { all -> all.filter { it.job.kind == kind && !it.job.state.hasEnded && it.job.state != JobState.Paused } }
        .distinctUntilChanged()
        .map { notices.progress(kind, it.sortedWith(runningFirst)) }
        .conflate()
        .paced(1.seconds)

    /** One notice when everything in a batch has come to rest. */
    private suspend fun onSettled(job: JobEntity) {
        if (job.errorCode == ErrorCode.TimeLimit) {
            hosts.standDown(job.kind)
            notices.showTimeLimit()
            return
        }
        val batch = job.batchId?.let { store.batch(it) } ?: return
        val all = store.inBatch(batch.id)
        if (all.all(store::isAtRest)) notices.showResult(batch, all)
        forget()
    }

    /** Removes links and private downloads that have been kept for long enough. */
    internal suspend fun forget() = store.forget(environment.settings.first().keepLinksFor)

    /** How the job system saves and removes files. Tests have no media storage. */
    internal class PublisherAccess(
        val publish: suspend (FinishedFile, Uri?, (Long) -> Unit) -> PublishedFile,
        val remove: suspend (Uri) -> Unit,
        val removeUnfinished: suspend (Uri?) -> Unit
    )

    companion object {
        private val runningFirst = compareByDescending<JobSnapshot> { it.job.state.isActive }
            .thenByDescending { it.job.priority }
            .thenBy { it.job.createdAt }

        fun create(
            context: Context,
            database: HistoryDatabase,
            staging: StagingArea,
            publisher: Publisher,
            inputs: InputReader,
            works: Set<JobWork>,
            environment: JobEnvironment
        ) = JobSystem(
            database = database,
            staging = staging,
            works = works,
            environment = environment,
            publisher = PublisherAccess(publisher::publish, publisher::remove, publisher::removeUnfinished),
            canRead = { inputs.canRead(Uri.parse(it)) },
            conditions = watchConditions(context),
            hosts = AndroidHosts(context),
            notices = JobNotices(context, environment),
            stops = StopHistory(context),
            now = System::currentTimeMillis,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            lowMemory = context.getSystemService(ActivityManager::class.java).isLowRamDevice
        )
    }
}

private fun <T> Flow<T>.paced(every: Duration): Flow<T> = flow {
    collect {
        emit(it)
        delay(every)
    }
}

/** What stands in place of an address when a job has several inputs. Only their copies can be read. */
internal object SeveralInputs {
    private const val START = "copies:"

    fun address(count: Int) = "$START$count"

    fun countIn(address: String): Int? =
        if (address.startsWith(START)) address.removePrefix(START).toIntOrNull() else null
}
