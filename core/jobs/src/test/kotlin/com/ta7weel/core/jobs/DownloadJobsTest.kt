package com.ta7weel.core.jobs

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.database.JobEntity
import com.ta7weel.core.database.TransferEntity
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.JobKind
import com.ta7weel.core.model.JobState
import java.io.File
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** What the queue does for downloads only: links, private ones, and connections that come and go. */
@RunWith(AndroidJUnit4::class)
class DownloadJobsTest {
    /** Does what the test says, and otherwise succeeds. */
    private class Scripted : JobWork {
        var script: suspend (JobTask) -> Unit = {}
        var runs = 0

        override fun handles(job: JobEntity) = true

        override suspend fun run(task: JobTask): List<ProducedFile> {
            runs++
            script(task)
            val file = File(task.folder.directory, "part").apply { appendText("x") }
            return listOf(ProducedFile(file, FileFormat.Mp4, name = "from the site"))
        }
    }

    private val work = Scripted()
    private val phone = TestPhone(setOf(work)).apply { startApp() }

    @After
    fun close() = phone.close()

    private fun download(isPrivate: Boolean = false) = NewJob(
        kind = JobKind.Download,
        inputName = "get.php",
        sourceLink = "https://files.example.org/get.php",
        options = "{}",
        isPrivate = isPrivate
    )

    private fun allJobs() = runBlocking { phone.database.jobs().observeAll().first() }

    private fun library() = runBlocking { phone.database.outputs().observeAll().first() }

    private fun waitUntil(condition: suspend () -> Boolean) = runBlocking { phone.within(10.seconds, condition) }

    @Test
    fun theHistoryShowsWhatTheLinkLedTo() {
        work.script = {
            it.found(name = "Film.mp4", size = 99, format = FileFormat.Mp4)
            it.found(size = null)
            it.startedAgain()
        }
        val (id) = phone.submit(download())
        val job = phone.waitFor(id, JobState.Done)
        assertEquals(listOf("Film.mp4", "film.mp4", 99L), listOf(job.inputName, job.searchName, job.inputSize))
        assertEquals(FileFormat.Mp4 to true, job.targetFormat to job.restarted)
        assertEquals("from the site.mp4", library().single().name)
    }

    @Test
    fun whatIsNeededToContinueLastsAsLongAsTheJob() {
        work.script = {
            phone.database.jobs().saveTransfer(TransferEntity(it.job.id, "x", resolvedAddress = "https://a.example"))
            if (it.job.attempt == 0) throw RetryLater(ErrorCode.ServerProblem, "Broken")
        }
        val (id) = phone.submit(download())
        waitUntil { phone.database.jobs().findTransfer(id) != null }
        phone.waitFor(id, JobState.Done)
        waitUntil { phone.database.jobs().findTransfer(id) == null }
    }

    /** A large file on a bad line can take hundreds of tries. */
    @Test
    fun aTryThatGotFurtherStartsTheCountAgain() {
        work.script = {
            if (work.runs < 12) throw RetryLater(ErrorCode.ServerProblem, "Broken", gotFurther = true)
        }
        val (id) = phone.submit(download())
        phone.waitFor(id, JobState.Done)
        assertEquals(12, work.runs)
    }

    @Test
    fun aDownloadThatCanContinuePausesAfterTooManyTries() {
        work.script = {
            File(it.folder.directory, "part").writeText("half")
            throw RetryLater(ErrorCode.ServerProblem, "Busy", canContinue = true)
        }
        val (id) = phone.submit(download())
        val job = phone.waitFor(id, JobState.Paused)
        assertEquals(ErrorCode.ServerProblem to 6, job.errorCode to work.runs)
        assertTrue("part" in phone.stagingFiles())
        work.script = {}
        runBlocking { phone.jobs.resume(id) }
        phone.waitFor(id, JobState.Done)
        assertEquals("halfx", phone.sharedFiles().values.single())
    }

    @Test
    fun aConnectionThatIsGoneCostsNoTry() {
        work.script = {
            phone.conditions.value = Conditions(NetworkState.None, tooHot = false)
            // The news travels on another thread.
            phone.jobs.conditions.first { it.network == NetworkState.None }
            throw RetryLater(ErrorCode.ServerProblem, "Broken", after = 1.hours)
        }
        val (id) = phone.submit(download())
        val job = phone.waitFor(id, JobState.Waiting)
        assertEquals(ErrorCode.NoConnection to 0, job.errorCode to job.attempt)
        work.script = {}
        phone.conditions.value = Conditions(NetworkState.Metered, tooHot = false)
        phone.waitFor(id, JobState.Done)
    }

    @Test
    fun aPrivateDownloadLeavesOnlyItsFile() {
        val (id) = phone.submit(download(isPrivate = true))
        waitUntil { allJobs().isEmpty() }
        assertEquals(emptyList<Any>(), library())
        assertNull(runBlocking { phone.database.jobs().find(id) })
        assertEquals(0, count("batch"))
        assertEquals(1, phone.sharedFiles().size)
    }

    @Test
    fun aPrivateDownloadThatFailedCanBeTriedAgain() {
        work.script = { throw FileFailure() }
        val (id) = phone.submit(download(isPrivate = true))
        phone.waitFor(id, JobState.Failed)
        work.script = {}
        runBlocking { phone.jobs.retry(id) }
        waitUntil { allJobs().isEmpty() }
        assertEquals(1, phone.sharedFiles().size)
    }

    private class FileFailure : FileProblem(ErrorCode.LinkExpired, "Gone")

    @Test
    fun aPrivateDownloadThatWasCancelledIsGone() {
        work.script = { awaitCancellation() }
        val (id) = phone.submit(download(isPrivate = true))
        phone.waitFor(id, JobState.Running)
        runBlocking { phone.jobs.cancel(id) }
        assertEquals(emptyList<Any>(), allJobs())
    }

    /** The app can be killed between the end of the download and the end of its entry. */
    @Test
    fun whatIsLeftOfAPrivateDownloadIsRemovedAtTheNextStart() {
        phone.kill()
        add("private", JobState.Done, ago = Duration.ZERO, isPrivate = true)
        add("old", JobState.Failed, ago = 2.days, isPrivate = true)
        add("new", JobState.Failed, ago = 1.hours, isPrivate = true)
        phone.restartApp()
        waitUntil { allJobs().map { it.id } == listOf("new") }
    }

    private fun add(id: String, state: JobState, ago: Duration, isPrivate: Boolean = false) = runBlocking {
        val time = System.currentTimeMillis() - ago.inWholeMilliseconds
        phone.database.jobs().insert(
            listOf(
                JobEntity(
                    id = id,
                    kind = JobKind.Download,
                    state = state,
                    inputName = id,
                    sourceLink = "https://a.example/$id",
                    options = "{}",
                    createdAt = time,
                    finishedAt = time,
                    isPrivate = isPrivate
                )
            )
        )
    }

    private fun linksLeft() = allJobs().filter { it.sourceLink != null }.map { it.id }.toSet()

    @Test
    fun linksAreForgottenWhenTheirTimeIsOver() {
        add("done now", JobState.Done, 1.seconds)
        add("done yesterday", JobState.Done, 30.hours)
        add("done last month", JobState.Done, 31.days)
        add("failed now", JobState.Failed, 1.seconds)
        add("failed yesterday", JobState.Cancelled, 30.hours)
        phone.settings.value = JobSettings(keepLinksFor = 30.days)
        waitUntil { linksLeft() == setOf("done now", "done yesterday", "failed now", "failed yesterday") }
        phone.settings.value = JobSettings(keepLinksFor = 1.days)
        waitUntil { linksLeft() == setOf("done now", "failed now") }
        phone.settings.value = JobSettings(keepLinksFor = Duration.ZERO)
        waitUntil { linksLeft() == setOf("failed now") }
        assertEquals("Only the links go", 5, allJobs().size)
    }

    @Test
    fun withoutLinkHistoryALinkGoesWithTheDownload() {
        phone.settings.value = JobSettings(keepLinksFor = Duration.ZERO)
        val (id) = phone.submit(download())
        phone.waitFor(id, JobState.Done)
        waitUntil { phone.job(id).sourceLink == null }
        assertFalse(phone.sharedFiles().isEmpty())
        assertNotNull(library().single())
    }

    private fun count(table: String): Int = runBlocking {
        phone.context.openOrCreateDatabase("history.db", 0, null).use { database ->
            database.rawQuery("SELECT COUNT(*) FROM $table", null).use {
                it.moveToFirst()
                it.getInt(0)
            }
        }
    }
}
