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
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
data class JobSnapshot(
    val job: JobEntity,
    val progress: JobProgressEntity? = null,
    val outputs: List<OutputEntity>,
    /** For "download then convert": the conversion. The two are one job for the user, under the id of the download. */
    val next: JobSnapshot? = null
) {
    /** The half that a linked job has got to. Any other job is its own. */
    val current: JobSnapshot get() = next?.takeIf { job.state == JobState.Done } ?: this

    /** False when another try gives the same answer, or when what it needs is gone. */
    val canRetry: Boolean
        get() {
            val job = current.job
            return when {
                job.state != JobState.Failed && job.state != JobState.Cancelled -> false
                job.state == JobState.Failed && job.errorCode in hopeless -> false
                job.kind == JobKind.Download -> job.sourceLink != null
                current !== this -> job.inputUri != null || this.job.sourceLink != null
                else -> true
            }
        }

    private companion object {
        val hopeless = setOf(
            ErrorCode.UnsupportedFormat,
            ErrorCode.RestrictedPlatform,
            ErrorCode.ProtectedStream,
            ErrorCode.TooLarge,
            ErrorCode.UnsafeFile,
            ErrorCode.NoSound,
            // A password is not kept, so only choosing the file again brings the question back.
            ErrorCode.PasswordNeeded,
            ErrorCode.NotAllowed,
            ErrorCode.NoText
        )
    }
}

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
    private val timing: Timing = Timing()
) {
    private val dao = database.jobs()
    private val store = JobStore(database, now)
    private val removeUnfinished = publisher.removeUnfinished
    private val awaitStorage = publisher.awaitStorage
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

    /** All jobs, the newest first. The two halves of a linked job are one entry. */
    val jobs: Flow<List<JobSnapshot>> = combine(
        dao.observeAllWithOutputs(),
        dao.observeAllProgress()
    ) { jobs, progress ->
        val progressOf = progress.associateBy { it.jobId }
        val all = jobs.map {
            JobSnapshot(it.job, progressOf[it.job.id], it.outputs.sortedBy(OutputEntity::createdAt))
        }
        joinHalves(all)
    }.conflate()

    private fun joinHalves(all: List<JobSnapshot>): List<JobSnapshot> {
        val nextOf = all.filter { it.job.follows != null }.associateBy { it.job.follows }
        if (nextOf.isEmpty()) return all
        val ids = all.map { it.job.id }.toSet()
        return all.filter { it.job.follows == null || it.job.follows !in ids }
            .map { first -> nextOf[first.job.id]?.let { first.copy(next = it) } ?: first }
    }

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
        // Just after a restart of the phone, every input would look as if it were gone.
        if (!awaitStorage()) Log.w("Ta7weelJobs", "The shared storage did not come")
        dao.findUnfinished().filter { it.state.isActive }.forEach { job ->
            stops.record(lastSeen = store.progress(job.id)?.updatedAt ?: job.startedAt ?: job.createdAt)
            val settled = if (!hasInput(job)) {
                store.move(job.id, JobEvent.Pause, ErrorCode.InputUnreadable, countInterruption = true)
            } else {
                store.interrupted(job)
            }
            if (settled?.state == JobState.Paused) onSettled(settled)
        }
        dao.findUnfinished().filter { it.follows != null }.forEach { next ->
            val download = store.find(checkNotNull(next.follows))
            if (download?.state == JobState.Failed || download?.state == JobState.Cancelled) giveUp(next)
        }
        scope.launch {
            try {
                removeUnfinished(environment.settings.first().saveFolder)
            } catch (e: RuntimeException) {
                // The storage can be broken or missing. The next start tries again.
                Log.w("Ta7weelJobs", "Unfinished files could not be removed: ${e.javaClass.name}")
            }
            hosts.cleanUpRegularly()
            JobKind.entries.forEach { ensureRunning(it) }
            // Now, and whenever the user chooses another time.
            environment.settings.map { it.keepLinksFor }.distinctUntilChanged().collect { forget() }
        }
    }

    private suspend fun findInputs(job: JobEntity): List<Uri> {
        val address = job.inputUri
        // The second half of a linked job has no address. Its input is what the first half left for it.
        if (address == null && job.follows == null) return emptyList()
        val copies = staging.inputsOf(job.id)
        val expected = address?.let(SeveralInputs::countIn)
        // Several inputs have no address to fall back on. A result without some of them would be wrong.
        if (copies.isNotEmpty() && copies.size == (expected ?: 1)) return copies.map(Uri::fromFile)
        if (address == null || expected != null || !canRead(address)) {
            throw FileProblem(ErrorCode.InputUnreadable, "The input is gone")
        }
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
        // Every job, with the id of the download it follows.
        val ordered = newJobs.flatMap { job ->
            val id = UUID.randomUUID().toString()
            listOfNotNull(Triple(id, job, null), job.then?.let { Triple(UUID.randomUUID().toString(), it, id) })
        }
        val created = ordered.mapIndexed { index, (id, job, follows) ->
            JobEntity(
                id = id,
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
                isPrivate = job.isPrivate,
                follows = follows
            )
        }
        ordered.forEach { (id, new) -> startCopy(id, listOfNotNull(new.copyOf) + new.joined) }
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

    // All of these take the id of either half of a linked job.

    suspend fun pause(id: String) {
        change(id, JobEvent.Pause) { runners.getValue(it.kind).stopWorker(it.id) }
    }

    suspend fun resume(id: String) {
        change(id, JobEvent.Resume) { ensureRunning(it.kind) }
    }

    /** Starts a failed or cancelled job again from the beginning. */
    suspend fun retry(id: String) {
        recovery.await()
        val halves = store.halvesOf(id)
        if (halves.size < 2) return change(id, JobEvent.Retry) { ensureRunning(it.kind) }
        val (download, next) = halves
        when {
            // The conversion comes back first, or the download could end without anybody waiting for its file.
            download.state != JobState.Done -> {
                store.move(next.id, JobEvent.Retry)
                store.move(download.id, JobEvent.Retry)
            }

            !next.state.hasEnded -> return

            // Cancelling deleted what had been downloaded.
            !hasInput(next) && download.sourceLink != null -> store.startOver(halves)

            else -> store.move(next.id, JobEvent.Retry)
        }
        JobKind.entries.forEach { ensureRunning(it) }
    }

    /** Starts every failed job again that has a chance. Returns how many. */
    suspend fun retryAllFailed(): Int {
        recovery.await()
        val failed = jobs.first().filter { it.current.job.state == JobState.Failed && it.canRetry }
        // The oldest first, so that they run in the order they were given in.
        failed.asReversed().forEach { retry(it.job.id) }
        return failed.size
    }

    /** Removes jobs from the list that ended at least this long ago. The files they made are not touched. */
    suspend fun clearHistory(olderThan: Duration = Duration.ZERO) {
        recovery.await()
        store.clear(endedBefore = now() - olderThan.inWholeMilliseconds)
    }

    /** Removes these jobs from the list, if they have ended. The files they made are not touched. */
    suspend fun deleteFromHistory(ids: Collection<String>) {
        recovery.await()
        store.delete(ids)
    }

    /** Returns when the work has stopped and its unfinished files are gone. */
    suspend fun cancel(id: String) {
        recovery.await()
        // The download comes first, or it could find nobody waiting for its file and save it as its own result.
        val halves = store.halvesOf(id)
        val stopped = halves.mapNotNull { store.move(it.id, JobEvent.Cancel) }
        if (stopped.isEmpty()) return
        halves.forEach { runners.getValue(it.kind).stopWorker(it.id) }
        halves.forEach {
            copies.cancel(it.id)
            staging.delete(it.id)
        }
        onSettled(stopped.last())
    }

    /** A conversion whose download did not succeed. */
    private suspend fun giveUp(next: JobEntity) {
        store.move(next.id, JobEvent.Cancel)
        staging.delete(next.id)
    }

    suspend fun cancelAll(kind: JobKind) {
        recovery.await()
        store.unfinished(kind).filter { it.state != JobState.Paused }.forEach { cancel(it.id) }
    }

    /** Lets one download use mobile data although the setting says Wi-Fi only. */
    suspend fun useAnyNetwork(id: String) {
        recovery.await()
        val job = store.halvesOf(id).firstOrNull() ?: return
        store.allowAnyNetwork(job.id)
        ensureRunning(job.kind)
    }

    private suspend fun change(id: String, event: JobEvent, then: suspend (JobEntity) -> Unit) {
        recovery.await()
        val halves = store.halvesOf(id)
        val job = halves.firstOrNull { it.state != JobState.Done } ?: halves.lastOrNull() ?: return
        store.move(job.id, event)?.let { then(it) }
    }

    private val watching = AtomicReference<Job>()

    /** Only then does Android allow most of what gives the app time in the background. */
    @Volatile
    internal var isVisible = false
        private set

    /** Call when the app comes to the front. Android then gives new background time, and allows new transfers. */
    fun onAppVisible() {
        isVisible = true
        val watch = scope.launch {
            recovery.await()
            dao.findUnfinished().filter(::goesOnWithTheApp).forEach { store.move(it.id, JobEvent.Resume) }
            runners.getValue(JobKind.Download).tryNow()
            notices.hideTimeLimit()
            // Read before, so that a change during the next line is not missed.
            var known = conditions.first().run { network to connection }
            JobKind.entries.forEach { ensureRunning(it) }
            // Android lets a download wait after each lost connection, longer each time. Nobody who looks at the app
            // has to wait for that.
            conditions.map { it.network to it.connection }.collect { now ->
                // Asking twice for the same network would replace a transfer that is just starting.
                if (now != known && now.first != NetworkState.None) ensureRunning(JobKind.Download)
                known = now
            }
        }
        watching.getAndSet(watch)?.cancel()
    }

    /** Call when the user has left the app. */
    fun onAppHidden() {
        isVisible = false
        watching.getAndSet(null)?.cancel()
    }

    /** Whoever opens the app wants the downloads that gave up on a bad connection. The ones they paused stay so. */
    private fun goesOnWithTheApp(job: JobEntity): Boolean = job.state == JobState.Paused && when (job.errorCode) {
        null, ErrorCode.StoppedByPhone -> false
        ErrorCode.TimeLimit -> true
        else -> job.kind == JobKind.Download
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

    /**
     * Android took the work away and calls that "by the user". It also says so when the cleaner of a phone stops the
     * app, and never when somebody uses its own button for that, because that one ends the process without a word.
     * So nobody has paused these jobs. They stay in the queue.
     *
     * Android does not start such work again by itself. Most of the time the app is closed too, and goes on when it is
     * opened. Where it is still there after a while, it asks for time itself.
     */
    internal fun onStoppedFromOutside(kind: JobKind) {
        stops.recordNow()
        scope.launch {
            delay(timing.askAgainAfter)
            ensureRunning(kind)
        }
    }

    internal suspend fun isRunning(kind: JobKind): Boolean = runners.getValue(kind).isOpen()

    internal fun planNext(kind: JobKind, next: NextRun?) {
        if (next == null) hosts.allDone(kind) else hosts.schedule(kind, next)
    }

    internal fun firstNotice(kind: JobKind): Notification = notices.progress(kind, emptyList())

    /** What the notification of a running queue shows, at most once a second. */
    internal fun progressNotices(kind: JobKind): Flow<Notification> = jobs
        .map { all ->
            all.map { it.current }
                .filter { it.job.kind == kind && !it.job.state.hasEnded && it.job.state != JobState.Paused }
        }
        .distinctUntilChanged()
        .map { notices.progress(kind, it.sortedWith(runningFirst)) }
        .conflate()
        .paced(1.seconds)

    /** One notice when everything in a batch has come to rest. */
    private suspend fun onSettled(job: JobEntity) {
        store.followerOf(job)?.takeUnless { it.state.hasEnded }?.let { next ->
            if (job.state == JobState.Done) {
                ensureRunning(next.kind)
            } else if (job.state.hasEnded) {
                giveUp(next)
            }
        }
        if (job.errorCode == ErrorCode.TimeLimit) {
            hosts.standDown(job.kind)
            notices.showTimeLimit()
            return
        }
        val batch = job.batchId?.let { store.batch(it) } ?: return
        val all = store.inBatch(batch.id)
        // A download that went on to its conversion is not a result of its own.
        val results = all.filterNot { half -> half.state == JobState.Done && all.any { it.follows == half.id } }
        if (store.areAtRest(all)) notices.showResult(batch, results)
        forget()
    }

    /** Removes links and private downloads that have been kept for long enough. */
    internal suspend fun forget() = store.forget(environment.settings.first().keepLinksFor)

    /** How the job system saves and removes files. Tests have no media storage. */
    internal class PublisherAccess(
        val publish: suspend (FinishedFile, Uri?, (Long) -> Unit) -> PublishedFile,
        val remove: suspend (Uri) -> Unit,
        /** False when it gave up. */
        val awaitStorage: suspend () -> Boolean = { true },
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
            environment: JobEnvironment,
            /** Everything runs here. It ends with the app, or with a test. */
            scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        ) = JobSystem(
            database = database,
            staging = staging,
            works = works,
            environment = environment,
            publisher = PublisherAccess(
                publish = publisher::publish,
                remove = publisher::remove,
                awaitStorage = { publisher.awaitStorage() },
                removeUnfinished = publisher::removeUnfinished
            ),
            canRead = { inputs.canRead(Uri.parse(it)) },
            conditions = watchConditions(context),
            hosts = AndroidHosts(context),
            notices = JobNotices(context, environment),
            stops = StopHistory(context),
            now = System::currentTimeMillis,
            scope = scope,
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
