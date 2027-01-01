package com.ta7weel.core.jobs

import android.net.Uri
import android.util.Log
import com.ta7weel.core.database.JobEntity
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.files.NotEnoughSpace
import com.ta7weel.core.files.SafeName
import com.ta7weel.core.files.StagingArea
import com.ta7weel.core.files.isStorageFull
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.JobKind
import com.ta7weel.core.model.JobState
import com.ta7weel.core.model.MediaKind
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Why the last host had to let go of the queue. */
internal enum class HostStop {
    /** Android took the time back. The jobs go on when it gives some again. */
    System,

    /** The six hours a day are used up. Only opening the app gives new time. */
    TimeLimit,

    /** The user stopped the notification's work from outside the app. */
    User
}

internal enum class NetworkNeed { Any, Unmetered }

/**
 * When a host has something to do. With neither value that is now. With both, each is a reason of its own.
 *
 * Downloads always name the network they need, also when it is there already.
 */
internal data class NextRun(val network: NetworkNeed? = null, val at: Long? = null)

/** Tests use shorter times. */
internal class Timing(
    val saveProgressEvery: Duration = 1.seconds,
    /** How long a stopping job is waited for. */
    val stopWithin: Duration = 2.seconds,
    /** How long the news of a lost connection can take to get to the app. */
    val hearWithin: Duration = 5.seconds,
    val firstRetry: Duration = 10.seconds,
    val longestRetry: Duration = 5.minutes,
    /**
     * A shorter wait is not worth giving the background time back for. Longer than any [retryDelay], because Android
     * gives a download no such time again before the app is opened.
     */
    val stayFor: Duration = 7.minutes,
    /** A download that got this much further is not the reason why the app was killed. */
    val realProgress: Long = 1024 * 1024
)

/** Nothing stands in the way of this job but the time of its next try. */
val JobEntity.isWaitingForNextTry: Boolean
    get() = state == JobState.Waiting && retryAt != null &&
        errorCode != ErrorCode.WaitingForWifi && errorCode != ErrorCode.NoConnection && errorCode != ErrorCode.TooHot

internal class RunnerParts(
    val store: JobStore,
    val works: Set<JobWork>,
    val staging: StagingArea,
    val results: ResultStore,
    val copies: InputCopies,
    /** Where the inputs of a job are now. Throws a [FileProblem] when they cannot be read any more. */
    val findInputs: suspend (JobEntity) -> List<Uri>,
    val conditions: Flow<Conditions>,
    val settings: Flow<JobSettings>,
    val lowMemory: Boolean,
    val now: () -> Long,
    val timing: Timing,
    val scope: CoroutineScope,
    /** Called after a job ended or paused by itself. */
    val onSettled: suspend (JobEntity) -> Unit
)

/**
 * Runs the jobs of one kind.
 *
 * It works for as long as at least one host holds it. A host is whatever Android lets run in the background: a
 * transfer job, a worker or a service. All of them share the same loop, so a job never runs twice.
 */
internal class QueueRunner(private val kind: JobKind, private val parts: RunnerParts) {
    private val store = parts.store
    private val gate = Mutex()

    /** Held while a loop winds down, so that the next one cannot start a job whose worker is still writing. */
    private val windingDown = Mutex()
    private var hosts = 0
    private var loop: Loop? = null

    /** The connection that the last tries were made with. */
    @Volatile
    private var usedConnection: Long? = null

    /** Jobs that wait because the other side named a time. */
    private val askedToWait: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Runs jobs until nothing is left to do now. Returns when to come back, or null for never. */
    suspend fun work(onStop: () -> HostStop = { HostStop.System }): NextRun? {
        val mine = gate.withLock {
            hosts++
            loop ?: Loop().also {
                loop = it
                it.start()
            }
        }
        try {
            return mine.result.await()
        } finally {
            withContext(NonCancellable) {
                val abandoned = gate.withLock {
                    hosts--
                    (hosts == 0 && loop === mine).also {
                        if (it) {
                            loop = null
                            windingDown.lock()
                        }
                    }
                }
                if (abandoned) {
                    try {
                        mine.stop(onStop())
                    } finally {
                        windingDown.unlock()
                    }
                    parts.scope.launch { watchForReason() }
                }
            }
        }
    }

    /** False means that a host is needed. A running loop has seen every job that was added before this call. */
    suspend fun isOpen(): Boolean = gate.withLock { loop != null }

    /** Waits until the worker of a job has stopped. The state must have been changed before. */
    suspend fun stopWorker(jobId: String) {
        val current = gate.withLock { loop } ?: return
        current.stopWorker(jobId)
    }

    /**
     * Puts the right reason on jobs that cannot run now, for when no host is there to do it. Returns what a new
     * host has to wait for, or null when there is nothing to run.
     */
    suspend fun plan(): NextRun? {
        val conditions = parts.conditions.first()
        val settings = parts.settings.first()
        noticeConnection(conditions)
        val jobs = store.unfinished(kind).filter { it.state == JobState.Queued || it.state == JobState.Waiting }
        if (jobs.isEmpty()) return null
        val blocks = jobs.map { job -> blockOf(job, conditions, settings).also { explain(job, it) } }
        val ready = jobs.filterIndexed { index, _ -> blocks[index].let { it == null || it == ErrorCode.TooHot } }
        return if (ready.isEmpty()) nextRun(jobs, settings) else NextRun(networkFor(ready, settings))
    }

    /**
     * Ends the wait of jobs that only wait for the next try. For when there is a reason to think that it goes better
     * now. A site that has named a time itself is still left alone until then.
     */
    suspend fun tryNow() = store.unfinished(kind)
        .filter { it.isWaitingForNextTry && it.id !in askedToWait }
        .forEach { store.move(it.id, JobEvent.Unblock) }

    /** Another Wi-Fi, or the same one with internet again. What failed before can work at once. */
    private suspend fun noticeConnection(conditions: Conditions) {
        if (kind != JobKind.Download || conditions.network == NetworkState.None) return
        val before = usedConnection
        usedConnection = conditions.connection
        if (before != null && before != conditions.connection) tryNow()
    }

    /**
     * Android can stop a host for a lost connection a moment before the app itself hears of it. The jobs would then
     * stand in line without a reason, until the connection is back.
     */
    private suspend fun watchForReason() {
        withTimeoutOrNull(parts.timing.hearWithin) { parts.conditions.collect { if (!isOpen()) plan() } }
    }

    /** Moves a job between queued and waiting. Returns true when that changed anything. */
    private suspend fun explain(job: JobEntity, block: ErrorCode?): Boolean = when {
        block == null && job.state == JobState.Waiting -> store.move(job.id, JobEvent.Unblock) != null

        block != null && (job.state == JobState.Queued || block != job.errorCode) ->
            store.move(job.id, JobEvent.Block, block, job.retryAt) != null

        else -> false
    }

    private fun blockOf(job: JobEntity, conditions: Conditions, settings: JobSettings): ErrorCode? {
        val retryAt = job.retryAt
        val wifiOnly = settings.wifiOnly && !job.anyNetwork
        return when {
            retryAt != null && retryAt > parts.now() -> job.errorCode ?: ErrorCode.Unknown
            kind == JobKind.Conversion -> if (conditions.tooHot) ErrorCode.TooHot else null
            conditions.network == NetworkState.None -> ErrorCode.NoConnection
            conditions.network == NetworkState.Metered && wifiOnly -> ErrorCode.WaitingForWifi
            else -> null
        }
    }

    private fun nextRun(waiting: List<JobEntity>, settings: JobSettings): NextRun {
        val (delayed, blocked) = waiting.partition { (it.retryAt ?: 0) > parts.now() }
        return NextRun(networkFor(blocked, settings), delayed.minOfOrNull { checkNotNull(it.retryAt) })
    }

    private fun networkFor(jobs: List<JobEntity>, settings: JobSettings): NetworkNeed? = when {
        kind == JobKind.Conversion || jobs.isEmpty() -> null
        jobs.any { !settings.wifiOnly || it.anyNetwork } -> NetworkNeed.Any
        else -> NetworkNeed.Unmetered
    }

    /** A video needs the whole phone. Pictures and sound can share it. Downloads mostly wait for the network. */
    private fun slots(settings: JobSettings): Int = when {
        kind == JobKind.Download -> settings.parallelDownloads
        parts.lowMemory -> 1
        else -> PARALLEL_CONVERSIONS
    }

    private fun slotsFor(job: JobEntity, all: Int): Int {
        val light = setOf(MediaKind.Image, MediaKind.Audio)
        val formats = listOfNotNull(job.sourceFormat, job.targetFormat)
        val isLight = formats.isNotEmpty() && formats.all { it.kind in light }
        return if (kind == JobKind.Download || isLight) 1 else all
    }

    private inner class Loop {
        private val supervisor = SupervisorJob(parts.scope.coroutineContext[Job])
        private val scope = CoroutineScope(parts.scope.coroutineContext + supervisor)
        private val workers = ConcurrentHashMap<String, Job>()
        private val wake = Channel<Unit>(Channel.CONFLATED)

        /** Held from the moment a job is running until its worker can be found, so that a cancel never misses it. */
        private val starting = Mutex()

        val result: Deferred<NextRun?> = scope.async(start = CoroutineStart.LAZY) { run() }

        fun start() {
            result.invokeOnCompletion { supervisor.complete() }
            result.start()
        }

        private suspend fun run(): NextRun? = coroutineScope {
            windingDown.withLock {}
            val signals =
                launch { merge(store.changes, parts.conditions, parts.settings).collect { wake.trySend(Unit) } }
            try {
                while (isActive) {
                    val pause = when (val step = step()) {
                        is Step.Wait -> step.atMost

                        is Step.Rest -> {
                            // A job added before the gate closes is still seen here. One added later gets a new host.
                            val last = gate.withLock {
                                step().also { if (it is Step.Rest && loop === this@Loop) loop = null }
                            }
                            if (last is Step.Rest) return@coroutineScope last.next
                            Duration.ZERO
                        }
                    }
                    if (pause != Duration.ZERO) withTimeoutOrNull(pause) { wake.receive() }
                }
                null
            } finally {
                signals.cancel()
            }
        }

        /** Looks at every job once, and brings what is running in line with it. */
        private suspend fun step(): Step {
            workers.entries.removeAll { it.value.isCompleted }
            val conditions = parts.conditions.first()
            val settings = parts.settings.first()
            noticeConnection(conditions)
            val jobs = store.unfinished(kind)
            // The user or a new condition can have changed a job that is running.
            (workers.keys - jobs.filter { it.state.isActive }.map { it.id }.toSet()).forEach { workers[it]?.cancel() }

            val ready = mutableListOf<JobEntity>()
            val waiting = mutableListOf<JobEntity>()
            var changed = false
            for (job in jobs) {
                val block = blockOf(job, conditions, settings)
                when (job.state) {
                    JobState.Running, JobState.Verifying -> if (!workers.containsKey(job.id)) {
                        store.interrupted(job)
                        changed = true
                    } else if (block != null && store.move(job.id, JobEvent.Block, block) != null) {
                        workers[job.id]?.cancel()
                    }

                    JobState.Queued, JobState.Waiting -> {
                        changed = explain(job, block) || changed
                        if (block == null) ready += job else waiting += job.copy(errorCode = block)
                    }

                    else -> Unit
                }
            }
            startNext(ready.filter { it.state == JobState.Queued }, slots(settings))
            return when {
                workers.isNotEmpty() -> Step.Wait(untilRetry(waiting))

                // What moved is looked at again, in its new state.
                changed || ready.isNotEmpty() -> Step.Wait(Duration.ZERO)

                waiting.isEmpty() -> Step.Rest(null)

                waiting.any(::isWorthStayingFor) -> Step.Wait(untilRetry(waiting))

                else -> Step.Rest(nextRun(waiting, settings))
            }
        }

        private fun isWorthStayingFor(job: JobEntity): Boolean {
            val soon = parts.now() + parts.timing.stayFor.inWholeMilliseconds
            // Nothing wakes an app when the phone has cooled down.
            return job.errorCode == ErrorCode.TooHot || (job.retryAt ?: 0) in parts.now()..soon
        }

        /** In order. A video at the front is not overtaken by pictures for ever. */
        private suspend fun startNext(ready: List<JobEntity>, slots: Int) {
            var free = slots - workers.keys.sumOf { id -> store.find(id)?.let { slotsFor(it, slots) } ?: 1 }
            for (job in ready) {
                val needed = slotsFor(job, slots)
                if (needed > free || workers.containsKey(job.id)) return
                starting.withLock {
                    val started = store.move(job.id, JobEvent.Start) ?: return@withLock
                    askedToWait -= job.id
                    free -= needed
                    workers[job.id] = scope.launch { execute(started) }.also { worker ->
                        worker.invokeOnCompletion { wake.trySend(Unit) }
                    }
                }
            }
        }

        private fun untilRetry(waiting: List<JobEntity>): Duration = waiting
            .mapNotNull { it.retryAt }
            .minOfOrNull { (it - parts.now()).milliseconds }
            ?.coerceIn(1.milliseconds, IDLE_CHECK)
            ?: IDLE_CHECK

        suspend fun stopWorker(jobId: String) {
            val worker = starting.withLock { workers[jobId] } ?: return
            // One that does not stop in time cleans up after itself when it does.
            withTimeoutOrNull(parts.timing.stopWithin) { worker.cancelAndJoin() }
        }

        /** Saves the state first, because Android can end the process a few seconds after it asked. */
        suspend fun stop(reason: HostStop) {
            result.cancelAndJoin()
            store.unfinished(kind).filter { it.state.isActive }.forEach { job ->
                val stopped = when (reason) {
                    HostStop.System -> store.move(job.id, JobEvent.Interrupt)
                    HostStop.TimeLimit -> store.move(job.id, JobEvent.Pause, ErrorCode.TimeLimit)
                    HostStop.User -> store.move(job.id, JobEvent.Pause)
                }
                workers[job.id]?.cancel()
                if (stopped != null && reason == HostStop.TimeLimit) parts.onSettled(stopped)
            }
            withTimeoutOrNull(parts.timing.stopWithin) { workers.values.forEach { it.cancelAndJoin() } }
            plan()
        }

        private suspend fun execute(job: JobEntity) {
            var settled: JobEntity? = null
            try {
                settled = finish(job)
            } catch (e: CancellationException) {
                if (!currentCoroutineContext().isActive) throw e
                // A timeout inside the work looks like a cancellation, but nobody asked for one.
                settled = withContext(NonCancellable) { fail(job, e) }
            } catch (e: Throwable) {
                settled = withContext(NonCancellable) { fail(job, e) }
            } finally {
                // The loop cancels a worker as soon as its job has ended. The last steps still have to happen.
                withContext(NonCancellable) {
                    cleanUp(job.id)
                    settled?.let { parts.onSettled(it) }
                }
            }
        }

        /** Returns the finished job, or null when it was stopped at the last moment. */
        private suspend fun finish(job: JobEntity): JobEntity? {
            parts.results.discard(job.id)
            val next = store.followerOf(job)?.takeUnless { it.state.hasEnded }
            if (next != null && parts.staging.inputOf(next.id) != null) {
                // The app was killed after the file was handed over, and before that was written down.
                store.move(job.id, JobEvent.Verify) ?: return null
                return withContext(NonCancellable) { store.move(job.id, JobEvent.Finish) }
            }
            val work = parts.works.firstOrNull { it.handles(job) }
                ?: throw FileProblem(ErrorCode.UnsupportedFormat, "Nothing can do this job")
            parts.copies.await(job.id)
            val inputs = parts.findInputs(job)
            val files = coroutineScope {
                val watcher = ProgressWatcher(job, parts)
                val watching = launch { watcher.watch() }
                try {
                    work.run(JobTask(job, parts.staging.folder(job.id), inputs, store.notesOf(job.id), watcher::report))
                } finally {
                    watching.cancel()
                    withContext(NonCancellable) { watcher.save() }
                }
            }
            store.move(job.id, JobEvent.Verify) ?: return null
            if (files.isEmpty() || files.any { it.file.length() == 0L }) {
                throw FileProblem(ErrorCode.DamagedFile, "The result is empty")
            }
            if (next == null) {
                val folder = parts.settings.first().saveFolder
                files.forEach { parts.results.save(job, it, folder) }
            } else {
                handOver(job, files.single(), next)
            }
            return withContext(NonCancellable) { store.move(job.id, JobEvent.Finish) }
        }

        /** The conversion gets the file itself, so a large one is never there twice. */
        private suspend fun handOver(job: JobEntity, file: ProducedFile, next: JobEntity) {
            val name = SafeName.forOutput(file.name ?: job.inputName, preset = null, file.format)
            store.setInput(next, name, file.file.length(), file.format)
            parts.staging.folder(next.id).takeIn(file.file, file.format)
        }

        /**
         * For a conversion that failed for good after its download succeeded. The user gets what was downloaded,
         * and another try starts from there. False when it could not be saved, and so must not be deleted.
         */
        private suspend fun keepOriginal(job: JobEntity): Boolean {
            val download = job.follows?.let { store.find(it) } ?: return true
            val input = parts.staging.inputOf(job.id) ?: return true
            val format = job.sourceFormat ?: return true
            if (store.find(job.id)?.state?.isActive != true) return true
            return try {
                val original = ProducedFile(input, format, name = job.inputName)
                val saved = parts.results.save(download, original, parts.settings.first().saveFolder)
                store.setInputUri(job.id, saved.uri)
                true
            } catch (e: FileProblem) {
                Log.w(TAG, "The downloaded file could not be saved: ${e.code}")
                false
            }
        }

        private suspend fun fail(job: JobEntity, cause: Throwable): JobEntity? {
            val code = when {
                cause is FileProblem -> cause.code
                cause.isStorageFull() -> ErrorCode.NotEnoughSpace
                else -> ErrorCode.Unknown
            }
            // The names of the user's files can be in a message, so the log gets only the kind of problem.
            val kinds = generateSequence(cause) { it.cause }.take(MOST_CAUSES).joinToString { it.javaClass.name }
            Log.w(TAG, "Job ended with $code after $kinds")
            return when {
                cause is RetryLater -> tryAgain(job, code, cause)

                // It can come back: a card that is put in again, or online storage that is offline.
                code == ErrorCode.InputUnreadable -> store.move(job.id, JobEvent.Pause, code)

                !keepOriginal(job) -> store.move(job.id, JobEvent.Pause, code)

                else -> store.move(job.id, JobEvent.Fail, code)
            }
        }

        private suspend fun tryAgain(job: JobEntity, code: ErrorCode, cause: RetryLater): JobEntity? {
            val failed = if (cause.gotFurther) 0 else job.attempt
            if (kind == JobKind.Download && parts.conditions.first().network == NetworkState.None) {
                // It was not the other side's fault, so it does not count.
                store.move(job.id, JobEvent.Block, ErrorCode.NoConnection, attempt = failed)
                return null
            }
            val mostRetries = if (cause.isPassing && kind == JobKind.Download) MAX_PATIENT_RETRIES else MAX_RETRIES
            if (failed >= mostRetries) {
                return store.move(job.id, if (cause.canContinue) JobEvent.Pause else JobEvent.Fail, code)
            }
            val wait = cause.after ?: retryDelay(failed, parts.timing, Random.nextDouble())
            val retryAt = parts.now() + wait.inWholeMilliseconds
            if (cause.after != null) askedToWait += job.id
            store.move(job.id, JobEvent.Block, code, retryAt, attempt = failed + 1)
            return null
        }

        /** Whatever ended the work, only a finished job keeps files, and only an unfinished one keeps its staging. */
        private suspend fun cleanUp(jobId: String) {
            val state = store.find(jobId)?.state
            if (state != JobState.Done) parts.results.discard(jobId)
            if (state == null || state.hasEnded) {
                parts.copies.cancel(jobId)
                parts.staging.delete(jobId)
                // A download that stopped late can still have handed its file over.
                store.halvesOf(jobId).filter { it.state.hasEnded }.forEach { parts.staging.delete(it.id) }
            }
        }
    }

    private sealed interface Step {
        data class Wait(val atMost: Duration) : Step

        data class Rest(val next: NextRun?) : Step
    }

    internal companion object {
        const val MAX_RETRIES = 5

        /** About three hours, because the waits stop growing at five minutes. */
        const val MAX_PATIENT_RETRIES = 40

        /** Exceptions can name each other as their cause. */
        private const val MOST_CAUSES = 5
        private const val PARALLEL_CONVERSIONS = 2

        /** More would be too large for a number, and is over the longest wait anyway. */
        private const val MOST_DOUBLINGS = 16
        private const val TAG = "Ta7weelJobs"

        /** Changes wake the loop at once. This only limits how long a missed one could go unseen. */
        private val IDLE_CHECK = 1.minutes

        /** Doubles each time. [chance] is from 0 to 1 and spreads the tries of many phones. */
        fun retryDelay(attempt: Int, timing: Timing, chance: Double): Duration =
            minOf(timing.firstRetry * (1 shl attempt.coerceAtMost(MOST_DOUBLINGS)), timing.longestRetry) *
                (0.75 + chance / 2)
    }
}

/** Writes progress to the database now and then, and stops the job before it fills the phone. */
private class ProgressWatcher(private val job: JobEntity, private val parts: RunnerParts) {
    private val jobId = job.id

    @Volatile
    private var latest: WorkProgress? = null
    private var saved: WorkProgress? = null
    private var savedAt = parts.now()
    private var speed: Long? = null
    private var first: Long? = null
    private var isWorking = false

    fun report(progress: WorkProgress) {
        latest = progress
    }

    suspend fun watch() {
        while (true) {
            delay(parts.timing.saveProgressEvery)
            save()
            if (parts.staging.freeBytes() == 0L) throw NotEnoughSpace(0, 0)
        }
    }

    suspend fun save() {
        val progress = latest ?: return
        if (progress == saved) return
        val now = parts.now()
        val before = saved
        if (before != null && now > savedAt) {
            val current = (progress.bytesDone - before.bytesDone).coerceAtLeast(0) * 1000 / (now - savedAt)
            // Smoothed, so that the time left does not jump about.
            speed = speed?.let { (it * 7 + current * 3) / 10 } ?: current
        }
        saved = progress
        savedAt = now
        parts.store.saveProgress(jobId, progress, speed, now)
        noticeRealProgress(progress)
    }

    /**
     * Some phones end the app again and again. A download loses nothing by that as long as it gets further each time,
     * so then it must never pause for it. A conversion starts from the beginning, and could go on like that for ever.
     */
    private suspend fun noticeRealProgress(progress: WorkProgress) {
        if (isWorking || job.kind != JobKind.Download) return
        val start = first ?: progress.bytesDone.also { first = it }
        if (progress.bytesDone - start < parts.timing.realProgress) return
        isWorking = true
        parts.store.forgetInterruptions(jobId)
    }
}
