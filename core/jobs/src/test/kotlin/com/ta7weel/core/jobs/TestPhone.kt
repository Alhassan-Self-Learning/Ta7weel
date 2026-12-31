package com.ta7weel.core.jobs

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.ta7weel.core.database.HistoryDatabase
import com.ta7weel.core.database.JobEntity
import com.ta7weel.core.files.FinishedFile
import com.ta7weel.core.files.PublishedFile
import com.ta7weel.core.files.StagingArea
import com.ta7weel.core.jobs.background.Hosts
import com.ta7weel.core.jobs.notice.JobNotices
import com.ta7weel.core.model.JobKind
import com.ta7weel.core.model.JobState
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals

/** A phone for the job system: storage, network, heat, and a system that kills and restarts the app. */
internal class TestPhone(
    works: Set<JobWork>? = null,
    private val timing: Timing = Timing(
        saveProgressEvery = 20.milliseconds,
        firstRetry = 50.milliseconds,
        longestRetry = 200.milliseconds,
        askAgainAfter = 100.milliseconds
    )
) {
    val context: Context = ApplicationProvider.getApplicationContext()
    val database = HistoryDatabase.open(context)
    val conditions = MutableStateFlow(Conditions(NetworkState.Unmetered, tooHot = false))
    val settings = MutableStateFlow(JobSettings())
    val stagingRoot = File(context.filesDir, "staging")
    val shared = File(context.filesDir, "shared").apply { mkdirs() }

    /** What the storage has left, after the reserve is taken off. */
    @Volatile
    var freeBytes = Long.MAX_VALUE / 2

    /** Addresses of inputs that cannot be read any more. */
    val goneInputs: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** False just after the phone was restarted. */
    val storageIsThere = MutableStateFlow(true)

    /** Waited for between two parts of a file that is being published. */
    var publishDelay: suspend () -> Unit = {}

    /** Without hosts, nothing gives the app time in the background. */
    var hostsAvailable = true
    val scheduled = CopyOnWriteArrayList<Pair<JobKind, NextRun>>()
    val stoodDown = CopyOnWriteArrayList<JobKind>()

    private val works = works ?: setOf(CountingWork(stepMillis = 5))
    private var process = Process()
    val jobs: JobSystem get() = process.jobs

    fun startApp() = process.jobs.start()

    /** Everything stops where it is, as when Android kills the app. Nothing gets to clean up or save. */
    fun kill() = process.dispatcher.kill()

    /** The app starts again, with only what was saved. */
    fun restartApp() {
        kill()
        process = Process()
        startApp()
    }

    fun stopHosts(reason: HostStop) = process.hosts.stop(reason)

    fun waitForHosts() = runBlocking {
        within(5.seconds) { process.hosts.running.all { it.isCompleted } }
    }

    fun job(id: String): JobEntity = runBlocking { checkNotNull(database.jobs().find(id)) }

    fun all(): List<JobEntity> = runBlocking { database.jobs().findUnfinished() }

    fun submit(vararg new: NewJob, title: String = "Batch"): List<String> = runBlocking {
        val batch = jobs.submit(title, new.toList())
        database.jobs().findInBatch(batch).map { it.id }
    }

    fun waitFor(id: String, state: JobState, atMost: Duration = 20.seconds): JobEntity {
        try {
            runBlocking { within(atMost) { job(id).state == state } }
        } catch (_: TimeoutCancellationException) {
            assertEquals("The job never got there: ${job(id)}", state, job(id).state)
        }
        return job(id)
    }

    /** Waits for the staging file, not for the saved progress, which can be a little behind. */
    fun waitForPercent(id: String, percent: Int, seconds: Int) = runBlocking {
        val bytes = seconds * CountingWork.BYTES_PER_SECOND * percent / 100
        within(20.seconds) { File(stagingRoot, "$id/count.txt").length() >= bytes }
    }

    suspend fun within(time: Duration, condition: suspend () -> Boolean) = withTimeout(time) {
        while (!condition()) delay(2)
    }

    fun sharedFiles(): Map<String, String> = shared.listFiles().orEmpty().associate { it.name to it.readText() }

    /** Reads what is there at the moment. Folders can disappear in between. */
    fun stagingFiles(): List<String> = stagingRoot.listFiles().orEmpty()
        .flatMap { folder -> listOf(folder) + folder.listFiles().orEmpty() }
        .map { it.name }

    fun close() {
        kill()
        // What was in the middle of a step could otherwise still show a notice in the next test.
        process.dispatcher.awaitEnd()
        database.close()
    }

    /** One life of the app. */
    private inner class Process {
        val dispatcher = MortalDispatcher()
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val hosts = TestHosts(scope) { jobs }
        val environment = object : JobEnvironment {
            override val settings = this@TestPhone.settings

            override fun localizedContext() = context

            override fun formatCount(value: Int) = value.toString()

            override fun formatPercent(value: Int) = "$value%"

            override fun openActivity() = Intent(Intent.ACTION_MAIN).setPackage(context.packageName)
        }
        val jobs: JobSystem = JobSystem(
            database = database,
            staging = StagingArea(
                stagingRoot,
                { freeBytes + StagingArea.RESERVE_BYTES },
                System::currentTimeMillis,
                dispatcher
            ),
            works = works,
            environment = environment,
            publisher = JobSystem.PublisherAccess(
                publish = ::publish,
                remove = { File(checkNotNull(it.path)).delete() },
                awaitStorage = { storageIsThere.first { it } }
            ) {
                shared.listFiles { file -> file.name.startsWith(".") }.orEmpty().forEach { it.delete() }
            },
            canRead = { it !in goneInputs },
            conditions = conditions,
            hosts = hosts,
            notices = JobNotices(context, environment),
            stops = StopHistory(context, sinceBoot = { 1_000_000 }),
            now = System::currentTimeMillis,
            scope = scope,
            timing = timing
        )

        /** Does what the real publisher does: a hidden file first, which gets its name when it is complete. */
        private suspend fun publish(finished: FinishedFile, folder: Uri?, onBytes: (Long) -> Unit): PublishedFile {
            val name = finished.originalName.substringBeforeLast('.') + "." + finished.format.extension
            val hidden = File(shared, ".pending-${UUID.randomUUID()}")
            try {
                hidden.outputStream().use { output ->
                    finished.file.readBytes().toList().chunked(100).forEach { part ->
                        publishDelay()
                        output.write(part.toByteArray())
                        onBytes(hidden.length())
                    }
                }
            } catch (e: Exception) {
                hidden.delete()
                throw e
            }
            val visible = synchronized(shared) {
                generateSequence(0) { it + 1 }
                    .map { File(shared, if (it == 0) name else "$it-$name") }
                    .first { !it.exists() }
                    .also { hidden.renameTo(it) }
            }
            return PublishedFile(Uri.fromFile(visible), visible.name, visible.length(), "Download/Ta7weel")
        }
    }

    private inner class TestHosts(private val scope: CoroutineScope, private val system: () -> JobSystem) : Hosts {
        /** Two callers can both ask for a host at the same moment, as on a real phone. */
        val running = CopyOnWriteArrayList<Job>()

        @Volatile
        private var reason = HostStop.System

        override fun schedule(kind: JobKind, next: NextRun) {
            scheduled += kind to next
            if (!hostsAvailable || next.at != null) return
            val network = conditions.value.network
            val connected = when (next.network) {
                null -> true
                NetworkNeed.Any -> network != NetworkState.None
                NetworkNeed.Unmetered -> network == NetworkState.Unmetered
            }
            if (!connected) return
            running += scope.launch {
                val rest = system().host(kind) { reason }
                system().planNext(kind, rest)
            }
        }

        fun stop(why: HostStop) {
            reason = why
            running.forEach { it.cancel() }
        }

        override fun allDone(kind: JobKind) = Unit

        override fun standDown(kind: JobKind) {
            stoodDown += kind
        }

        override fun cleanUpRegularly() = Unit
    }

    /** After [kill], nothing that waits for a turn ever gets one. */
    private class MortalDispatcher : CoroutineDispatcher() {
        private val threads: ExecutorService = Executors.newFixedThreadPool(4) { Thread(it).apply { isDaemon = true } }

        @Volatile
        private var alive = true

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            if (!alive) return
            try {
                threads.execute { if (alive) block.run() }
            } catch (_: RejectedExecutionException) {
                // Killed at this very moment.
            }
        }

        fun kill() {
            alive = false
        }

        fun awaitEnd() {
            threads.shutdown()
            threads.awaitTermination(5, TimeUnit.SECONDS)
        }
    }
}
