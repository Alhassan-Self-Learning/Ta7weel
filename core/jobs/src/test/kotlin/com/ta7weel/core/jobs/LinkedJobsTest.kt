package com.ta7weel.core.jobs

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.database.JobEntity
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.JobKind
import com.ta7weel.core.model.JobState
import java.io.File
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** "Download, then convert": two halves that are one job for the user. */
@RunWith(AndroidJUnit4::class)
class LinkedJobsTest {
    /** Each half does what the test says, and otherwise succeeds. */
    private class Halves : JobWork {
        var download: suspend (JobTask) -> Unit = {}
        var convert: suspend (JobTask) -> Unit = {}
        val runs = mutableListOf<JobKind>()

        override fun handles(job: JobEntity) = true

        fun has(kind: JobKind) = synchronized(runs) { kind in runs }

        override suspend fun run(task: JobTask): List<ProducedFile> {
            synchronized(runs) { runs += task.job.kind }
            val file = File(task.folder.directory, "result")
            return if (task.job.kind == JobKind.Download) {
                file.writeText("film")
                download(task)
                listOf(ProducedFile(file, FileFormat.WebM, name = "The film"))
            } else {
                file.writeText("half a sound")
                convert(task)
                file.writeText("sound of " + File(checkNotNull(task.input?.path)).readText())
                listOf(ProducedFile(file, FileFormat.Mp3))
            }
        }
    }

    private class Broken(code: ErrorCode) : FileProblem(code, "Broken")

    private val work = Halves()
    private val phone = TestPhone(setOf(work)).apply { startApp() }

    @After
    fun close() = phone.close()

    private fun linked(isPrivate: Boolean = false) = NewJob(
        kind = JobKind.Download,
        inputName = "film.mp4",
        sourceLink = "https://files.example.org/film.mp4",
        options = "{}",
        isPrivate = isPrivate,
        then = NewJob(
            JobKind.Conversion,
            inputName = "film.mp4",
            sourceFormat = FileFormat.Mp4,
            targetFormat = FileFormat.Mp3,
            options = "{}",
            isPrivate = isPrivate
        )
    )

    private fun submit(isPrivate: Boolean = false) = phone.submit(linked(isPrivate)).let { (first, next) ->
        first to
            next
    }

    private fun waitUntil(condition: suspend () -> Boolean) = runBlocking { phone.within(10.seconds, condition) }

    private fun snapshot() = runBlocking { phone.jobs.jobs.first() }.single()

    private fun library() = runBlocking { phone.database.outputs().observeAll().first() }

    private fun waitUntilNothingIsStaged() = waitUntil { phone.stagingFiles().isEmpty() }

    @Test
    fun theFileGoesFromOneHalfToTheOther() {
        val (download, conversion) = submit()
        val done = phone.waitFor(conversion, JobState.Done)
        assertEquals(mapOf("The film.mp3" to "sound of film"), phone.sharedFiles())
        assertEquals(
            "The content decides what is converted, not the link",
            listOf("The film.webm", FileFormat.WebM, 4L),
            listOf(done.inputName, done.sourceFormat, done.inputSize)
        )
        val output = library().single()
        assertEquals(conversion to FileFormat.WebM, output.jobId to output.sourceFormat)
        waitUntilNothingIsStaged()
        val shown = snapshot()
        assertEquals(listOf(download, conversion), listOf(shown.job.id, shown.current.job.id))
    }

    @Test
    fun theConversionWaitsWithoutKeepingAnythingAwake() {
        phone.conditions.value = Conditions(NetworkState.None, tooHot = false)
        val (download, conversion) = submit()
        phone.waitFor(download, JobState.Waiting)
        assertEquals(JobState.Queued, phone.job(conversion).state)
        assertEquals(listOf(JobKind.Download), phone.scheduled.map { it.first }.distinct())
        phone.conditions.value = Conditions(NetworkState.Unmetered, tooHot = false)
        runBlocking { phone.jobs.onAppVisible() }
        phone.waitFor(conversion, JobState.Done)
    }

    @Test
    fun cancellingDuringTheDownloadStopsBoth() {
        work.download = { awaitCancellation() }
        val (download, conversion) = submit()
        waitUntil { phone.stagingFiles().contains("result") }
        runBlocking { phone.jobs.cancel(download) }
        assertEquals(emptyList<String>(), phone.stagingFiles())
        assertEquals(
            listOf(JobState.Cancelled, JobState.Cancelled),
            listOf(phone.job(download).state, phone.job(conversion).state)
        )
        assertEquals(emptyMap<String, String>(), phone.sharedFiles())
        assertEquals(listOf(JobKind.Download), work.runs)
    }

    @Test
    fun cancellingDuringTheConversionStopsItAndRemovesBothFiles() {
        work.convert = { awaitCancellation() }
        val (download, conversion) = submit()
        waitUntil { phone.stagingFiles().containsAll(listOf(conversion, "input.webm", "result")) }
        runBlocking { phone.jobs.cancel(download) }
        assertEquals(emptyList<String>(), phone.stagingFiles())
        assertEquals(JobState.Cancelled, phone.job(conversion).state)
        assertEquals(JobState.Cancelled, snapshot().current.job.state)
        assertEquals(emptyMap<String, String>(), phone.sharedFiles())
        assertEquals(emptyList<Any>(), library())
    }

    @Test
    fun eitherIdCancelsBothHalves() {
        work.download = { awaitCancellation() }
        val (download, conversion) = submit()
        phone.waitFor(download, JobState.Running)
        runBlocking { phone.jobs.cancel(conversion) }
        assertEquals(JobState.Cancelled, phone.job(download).state)
    }

    @Test
    fun aDownloadThatFailsTakesTheConversionWithItAndBothCanBeTriedAgain() {
        work.download = { throw Broken(ErrorCode.LinkExpired) }
        val (download, conversion) = submit()
        phone.waitFor(download, JobState.Failed)
        phone.waitFor(conversion, JobState.Cancelled)
        assertEquals(ErrorCode.LinkExpired, snapshot().current.job.errorCode)
        assertTrue(snapshot().canRetry)
        work.download = {}
        assertEquals(1, runBlocking { phone.jobs.retryAllFailed() })
        phone.waitFor(conversion, JobState.Done)
        assertEquals(setOf("The film.mp3"), phone.sharedFiles().keys)
    }

    @Test
    fun aConversionThatFailsLeavesTheDownloadedFile() {
        work.convert = { throw Broken(ErrorCode.UnsupportedFormat) }
        val (_, conversion) = submit()
        phone.waitFor(conversion, JobState.Failed)
        assertEquals(mapOf("The film.webm" to "film"), phone.sharedFiles())
        assertEquals("The film.webm" to null, library().single().let { it.name to it.sourceFormat })
        assertEquals(false, snapshot().canRetry)
        waitUntilNothingIsStaged()
    }

    @Test
    fun anotherTryOfTheConversionNeedsNoDownload() {
        work.convert = { throw Broken(ErrorCode.DamagedFile) }
        val (download, conversion) = submit()
        phone.waitFor(conversion, JobState.Failed)
        work.convert = {}
        runBlocking { phone.jobs.retry(download) }
        phone.waitFor(conversion, JobState.Done)
        assertEquals(mapOf("The film.webm" to "film", "The film.mp3" to "sound of film"), phone.sharedFiles())
        assertEquals(listOf(JobKind.Download, JobKind.Conversion, JobKind.Conversion), work.runs)
    }

    /** Failing would delete the only copy. */
    @Test
    fun whatCannotBeSavedIsKeptUntilThereIsRoom() {
        work.convert = { throw Broken(ErrorCode.NotEnoughSpace) }
        phone.publishDelay = { throw Broken(ErrorCode.NotEnoughSpace) }
        val (download, conversion) = submit()
        assertEquals(ErrorCode.NotEnoughSpace, phone.waitFor(conversion, JobState.Paused).errorCode)
        assertTrue("input.webm" in phone.stagingFiles())
        phone.publishDelay = {}
        work.convert = {}
        runBlocking { phone.jobs.resume(download) }
        phone.waitFor(conversion, JobState.Done)
        assertEquals(1, work.runs.count { it == JobKind.Download })
    }

    @Test
    fun afterCancellingTheConversionAnotherTryDownloadsAgain() {
        work.convert = { awaitCancellation() }
        val (download, conversion) = submit()
        phone.waitFor(conversion, JobState.Running)
        runBlocking { phone.jobs.cancel(download) }
        assertTrue(snapshot().canRetry)
        work.convert = {}
        runBlocking { phone.jobs.retry(download) }
        phone.waitFor(conversion, JobState.Done)
        assertEquals(2, work.runs.count { it == JobKind.Download })
        assertEquals(setOf("The film.mp3"), phone.sharedFiles().keys)
    }

    @Test
    fun pausingAndContinuingReachTheHalfThatRuns() {
        work.convert = { awaitCancellation() }
        val (download, conversion) = submit()
        phone.waitFor(conversion, JobState.Running)
        runBlocking { phone.jobs.pause(download) }
        assertEquals(JobState.Paused, phone.job(conversion).state)
        assertTrue("input.webm" in phone.stagingFiles())
        work.convert = {}
        runBlocking { phone.jobs.resume(download) }
        phone.waitFor(conversion, JobState.Done)
    }

    @Test
    fun theAppCanBeKilledInEitherHalf() {
        work.download = { awaitCancellation() }
        val (_, conversion) = submit()
        // A job counts as running a moment before its work begins.
        waitUntil { work.has(JobKind.Download) }
        phone.kill()
        work.download = {}
        work.convert = { awaitCancellation() }
        phone.restartApp()
        waitUntil { work.has(JobKind.Conversion) }
        phone.kill()
        work.convert = {}
        phone.restartApp()
        phone.waitFor(conversion, JobState.Done)
        assertEquals("What is there is not downloaded again", 2, work.runs.count { it == JobKind.Download })
        assertEquals(setOf("The film.mp3"), phone.sharedFiles().keys)
    }

    /** Between handing the file over and writing that down. */
    @Test
    fun aFileThatWasHandedOverIsNotDownloadedAgain() {
        phone.hostsAvailable = false
        val (download, conversion) = submit()
        File(phone.stagingRoot, conversion).mkdirs()
        File(phone.stagingRoot, "$conversion/input.webm").writeText("film")
        runBlocking { phone.database.jobs().changeState(download, JobState.Queued, JobState.Running) }
        phone.hostsAvailable = true
        phone.restartApp()
        phone.waitFor(conversion, JobState.Done)
        assertEquals(listOf(JobKind.Conversion), work.runs)
    }

    @Test
    fun aHalfLeftBehindByACrashIsCancelledAtTheNextStart() {
        phone.hostsAvailable = false
        val (download, conversion) = submit()
        phone.kill()
        runBlocking {
            phone.database.jobs().changeState(download, JobState.Queued, JobState.Failed, ErrorCode.LinkExpired)
        }
        phone.restartApp()
        phone.waitFor(conversion, JobState.Cancelled)
    }

    @Test
    fun aPrivateLinkedJobLeavesOnlyItsFile() {
        submit(isPrivate = true)
        waitUntil { phone.sharedFiles().isNotEmpty() && runBlocking { phone.jobs.jobs.first() }.isEmpty() }
        assertEquals(setOf("The film.mp3"), phone.sharedFiles().keys)
        assertEquals(emptyList<Any>(), library())
    }

    @Test
    fun aPrivateLinkedJobThatFailedKeepsBothHalvesForAnotherTry() {
        work.download = { throw Broken(ErrorCode.LinkExpired) }
        val (download, conversion) = submit(isPrivate = true)
        phone.waitFor(conversion, JobState.Cancelled)
        runBlocking { phone.jobs.forget() }
        assertEquals(JobState.Failed, phone.job(download).state)
        work.download = {}
        runBlocking { phone.jobs.retry(download) }
        waitUntil { phone.sharedFiles().isNotEmpty() && runBlocking { phone.jobs.jobs.first() }.isEmpty() }
    }

    @Test
    fun clearingTheHistoryKeepsEveryFile() {
        val (_, conversion) = submit()
        phone.waitFor(conversion, JobState.Done)
        waitUntilNothingIsStaged()
        val files = phone.sharedFiles()
        runBlocking { phone.jobs.clearHistory(olderThan = 7.days) }
        assertEquals("It is not old enough", 1, runBlocking { phone.jobs.jobs.first() }.size)
        runBlocking { phone.jobs.clearHistory() }
        assertEquals(emptyList<Any>(), runBlocking { phone.jobs.jobs.first() })
        assertNull(runBlocking { phone.database.jobs().find(conversion) })
        assertEquals(files, phone.sharedFiles())
        val kept = library().single()
        assertEquals("The film.mp3" to FileFormat.WebM, kept.name to kept.sourceFormat)
    }

    @Test
    fun clearingTheHistoryLeavesWhatIsStillRunning() {
        work.convert = { awaitCancellation() }
        val (download, conversion) = submit()
        phone.waitFor(conversion, JobState.Running)
        runBlocking { phone.jobs.clearHistory() }
        assertEquals(download to conversion, snapshot().let { it.job.id to it.next?.job?.id })
    }

    @Test
    fun deletingOneEntryKeepsItsFileAndTheOthers() {
        val (_, conversion) = submit()
        phone.waitFor(conversion, JobState.Done)
        val (other, otherConversion) = submit()
        phone.waitFor(otherConversion, JobState.Done)
        waitUntilNothingIsStaged()
        val files = phone.sharedFiles()
        runBlocking { phone.jobs.deleteFromHistory(listOf(conversion)) }
        assertEquals(other, snapshot().job.id)
        assertEquals(files, phone.sharedFiles())
        assertEquals(2, library().size)
    }

    @Test
    fun whatIsStillRunningCannotBeDeleted() {
        work.convert = { awaitCancellation() }
        val (download, conversion) = submit()
        phone.waitFor(conversion, JobState.Running)
        runBlocking { phone.jobs.deleteFromHistory(listOf(download)) }
        assertEquals(download to conversion, snapshot().let { it.job.id to it.next?.job?.id })
    }
}
