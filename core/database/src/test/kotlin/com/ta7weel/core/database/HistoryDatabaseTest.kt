package com.ta7weel.core.database

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.cash.turbine.test
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FolderProblem
import com.ta7weel.core.model.JobKind
import com.ta7weel.core.model.JobState
import com.ta7weel.core.model.ResultNote
import com.ta7weel.core.model.SearchText
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HistoryDatabaseTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private var database = HistoryDatabase.open(context)
    private val jobs get() = database.jobs()
    private val outputs get() = database.outputs()

    @After
    fun close() = database.close()

    private fun job(id: String, name: String = "$id.mp4", batch: String? = null, created: Long = 0) = JobEntity(
        id = id,
        batchId = batch,
        kind = JobKind.Conversion,
        inputUri = "content://media/$id",
        inputName = name,
        options = """{"version":1}""",
        createdAt = created
    )

    private fun output(id: String, jobId: String?, name: String = "$id.mp3") = OutputEntity(
        id = id,
        jobId = jobId,
        uri = "content://media/$id",
        name = name,
        mimeType = "audio/mpeg",
        size = 10,
        createdAt = 0
    )

    @Test
    fun everythingSurvivesClosingTheApp() = runBlocking {
        val saved = job("a", "محاضرة 4.mkv").copy(errorCode = ErrorCode.StoppedByPhone, startedAt = 5)
        jobs.insert(listOf(saved))
        database.close()
        database = HistoryDatabase.open(context)
        assertEquals(saved, jobs.find("a"))
    }

    @Test
    fun aStateChangesOnlyFromTheExpectedState() = runBlocking {
        jobs.insert(listOf(job("a")))
        assertEquals(1, jobs.changeState("a", JobState.Queued, JobState.Running))
        assertEquals(
            "A second worker must not get the job",
            0,
            jobs.changeState("a", JobState.Queued, JobState.Running)
        )
        assertEquals(1, jobs.changeState("a", JobState.Running, JobState.Failed, ErrorCode.DamagedFile))
        assertEquals(ErrorCode.DamagedFile, jobs.find("a")?.errorCode)
    }

    @Test
    fun aChangeKeepsWhatItIsNotTold() = runBlocking {
        jobs.insert(listOf(job("a").copy(attempt = 2, interruptions = 1)))
        jobs.changeState("a", JobState.Queued, JobState.Running, startedAt = 7)
        jobs.changeState("a", JobState.Running, JobState.Waiting, ErrorCode.NoConnection, retryAt = 9, attempt = 3)
        val waiting = checkNotNull(jobs.find("a"))
        assertEquals(listOf(3, 1), listOf(waiting.attempt, waiting.interruptions))
        assertEquals(listOf<Long?>(7, 9, null), listOf(waiting.startedAt, waiting.retryAt, waiting.finishedAt))
        jobs.changeState("a", JobState.Waiting, JobState.Queued)
        assertNull("The old reason must not stay", jobs.find("a")?.errorCode)
        assertNull(jobs.find("a")?.retryAt)
    }

    @Test
    fun unfinishedJobsComeInTheOrderTheyRun() = runBlocking {
        jobs.insert(
            listOf(
                job("late", created = 2),
                job("early", created = 1),
                job("urgent", created = 3).copy(priority = 1),
                job("done").copy(state = JobState.Done),
                job("failed").copy(state = JobState.Failed),
                job("cancelled").copy(state = JobState.Cancelled),
                job("paused", created = 4).copy(state = JobState.Paused)
            )
        )
        assertEquals(listOf("urgent", "early", "late", "paused"), jobs.findUnfinished().map { it.id })
    }

    @Test
    fun progressDoesNotRefreshTheList() = runBlocking {
        jobs.insert(listOf(job("a")))
        jobs.observeAll().test {
            assertEquals(listOf("a"), awaitItem().map { it.id })
            repeat(3) { jobs.saveProgress(JobProgressEntity("a", bytesDone = it * 100L, updatedAt = it.toLong())) }
            assertEquals(200L, jobs.observeAllProgress().first().single().bytesDone)
            expectNoEvents()
            jobs.changeState("a", JobState.Queued, JobState.Running)
            assertEquals(JobState.Running, awaitItem().single().state)
        }
    }

    @Test
    fun deletingAJobKeepsItsFilesInTheLibrary() = runBlocking {
        jobs.insert(listOf(job("a")))
        jobs.saveProgress(JobProgressEntity("a", bytesDone = 1, updatedAt = 0))
        jobs.saveTransfer(TransferEntity("a", "a/1.part", "\"tag\"", null, "https://example.org/a"))
        outputs.insert(output("o", "a"))

        jobs.delete("a")

        assertEquals(emptyList<JobProgressEntity>(), jobs.observeAllProgress().first())
        assertNull(jobs.findTransfer("a"))
        val kept = outputs.observeAll().first().single()
        assertEquals("o" to null, kept.id to kept.jobId)
    }

    @Test(expected = SQLiteConstraintException::class)
    fun progressNeedsAJob(): Unit = runBlocking {
        jobs.saveProgress(JobProgressEntity("nobody", bytesDone = 1, updatedAt = 0))
    }

    @Test
    fun searchFindsArabicVariantsInFileNamesAndTitles() = runBlocking {
        jobs.insert(BatchEntity("b", "صور الرحلة", createdAt = 0))
        jobs.insert(listOf(job("a", "أحمد.mp4", created = 1), job("b", "100%_done.png", batch = "b", created = 2)))
        outputs.insert(output("o", null, "محاضرة الأحياء.mp3"))

        suspend fun found(text: String) = jobs.observeMatching(SearchText.normalize(text)).first().map { it.id }
        assertEquals(listOf("a"), found("احمد"))
        assertEquals(listOf("b"), found("رحله"))
        assertEquals(listOf("b"), found("100%"))
        assertEquals("% is a letter here, not a wildcard", emptyList<String>(), found("a%m"))
        assertEquals(1, outputs.observeMatching(SearchText.normalize("محاضره الاحياء")).first().size)
    }

    @Test
    fun missingFilesAreMarkedAndCanBeRemoved() = runBlocking {
        outputs.insert(output("o", null))
        outputs.setMissing("o", true)
        assertEquals(true, outputs.observeAll().first().single().missing)
        outputs.delete("o")
        assertEquals(emptyList<OutputEntity>(), outputs.observeAll().first())
    }

    @Test
    fun aRenamedOrMovedFileIsFoundUnderItsNewName() = runBlocking {
        outputs.insert(output("o", null).copy(missing = true, folderProblem = FolderProblem.Full))
        outputs.setPlace("o", "content://new/1", "إجازة.jpg", "Trips")
        val moved = outputs.observeMatching(SearchText.normalize("اجازه")).first().single()
        assertEquals(listOf("content://new/1", "إجازة.jpg", "Trips"), listOf(moved.uri, moved.name, moved.folder))
        assertEquals("What was wrong before does not matter now", false to null, moved.missing to moved.folderProblem)
    }

    @Test
    fun aConversionIsHeldUntilItsDownloadIsDone() = runBlocking {
        suspend fun ready(kind: JobKind) = jobs.findReady(kind).map { it.id }
        val download = job("download").copy(kind = JobKind.Download)
        jobs.insert(listOf(download, job("next").copy(follows = "download"), job("lost").copy(follows = "x")))
        assertEquals(listOf("lost"), ready(JobKind.Conversion))
        assertEquals(listOf("download"), ready(JobKind.Download))
        assertEquals("next", jobs.findFollower("download")?.id)
        jobs.changeState("download", JobState.Queued, JobState.Done)
        assertEquals(listOf("lost", "next"), ready(JobKind.Conversion))
        assertEquals(emptyList<String>(), ready(JobKind.Download))
    }

    @Test
    fun clearingTheHistoryKeepsFilesAndWhatIsNotFinished() = runBlocking {
        jobs.insert(BatchEntity("old", "Old", createdAt = 0))
        jobs.insert(BatchEntity("mixed", "Mixed", createdAt = 0))
        fun ended(id: String, at: Long, batch: String? = null) =
            job(id, batch = batch).copy(state = JobState.Done, finishedAt = at)
        jobs.insert(
            listOf(
                ended("a", 1, "old"),
                ended("b", 1, "mixed"),
                ended("new", 9, "mixed"),
                job("running").copy(state = JobState.Running),
                ended("download", 1),
                job("conversion").copy(state = JobState.Running, follows = "download"),
                ended("first", 1),
                ended("second", 9).copy(follows = "first")
            )
        )
        outputs.insert(output("o", "a"))
        jobs.clearEnded(endedBefore = 5)
        assertEquals(
            setOf("new", "running", "download", "conversion", "first", "second"),
            jobs.observeAll().first().map { it.id }.toSet()
        )
        assertEquals("o" to null, outputs.observeAll().first().single().let { it.id to it.jobId })
        assertNull(jobs.findBatch("old"))
        assertEquals("mixed", jobs.findBatch("mixed")?.id)
        jobs.clearEnded(endedBefore = 9)
        assertEquals(
            setOf("running", "download", "conversion"),
            jobs.observeAll().first().map { it.id }.toSet()
        )
    }

    @Test
    fun deletingSingleJobsKeepsFilesAndWhatIsNotFinished() = runBlocking {
        jobs.insert(BatchEntity("pair", "Pair", createdAt = 0))
        jobs.insert(BatchEntity("alone", "Alone", createdAt = 0))
        fun ended(id: String, batch: String? = null, follows: String? = null) =
            job(id, batch = batch).copy(state = JobState.Failed, follows = follows)
        jobs.insert(
            listOf(
                ended("a", "alone"),
                ended("b", "pair"),
                ended("c", "pair"),
                job("running").copy(state = JobState.Running),
                ended("download"),
                job("conversion").copy(follows = "download"),
                ended("first"),
                ended("second", follows = "first"),
                ended("third"),
                ended("fourth", follows = "third"),
                ended("orphan", follows = "cleared")
            )
        )
        outputs.insert(output("o", "a"))
        jobs.deleteEnded(listOf("a", "b", "running", "download", "conversion", "first", "fourth", "orphan", "unknown"))
        assertEquals(
            "One half takes the other with it, and never while that one has something to do",
            setOf("c", "running", "download", "conversion"),
            jobs.observeAll().first().map { it.id }.toSet()
        )
        assertEquals("o" to null, outputs.observeAll().first().single().let { it.id to it.jobId })
        assertNull(jobs.findBatch("alone"))
        assertEquals("pair", jobs.findBatch("pair")?.id)
    }

    @Test
    fun whatThePhoneCanEncodeIsForgottenAfterASystemUpdate() = runBlocking {
        val codecs = database.encoderCapabilities()
        codecs.replaceAll(listOf(EncoderCapabilityEntity("video/avc", "{}", "build-1")))
        assertEquals(1, codecs.findFor("build-1").size)
        assertEquals(0, codecs.findFor("build-2").size)
        codecs.replaceAll(listOf(EncoderCapabilityEntity("video/avc", "{}", "build-2")))
        assertEquals(1, codecs.findFor("build-2").size)
    }

    /** The database holds these names. Changing one here without a migration would lose the user's history. */
    @Test
    fun storedNamesHaveNotChanged() {
        assertEquals("Conversion Download", JobKind.entries.joinToString(" "))
        assertEquals(
            "Queued Waiting Running Paused Verifying Done Failed Cancelled",
            JobState.entries.joinToString(" ")
        )
        assertEquals(
            "NoConnection WaitingForWifi LinkExpired SignInNeeded RestrictedPlatform ProtectedStream NotEnoughSpace " +
                "UnsupportedFormat DamagedFile StoppedByPhone InputUnreadable CannotSave Unknown TooHot TimeLimit " +
                "TooLarge ServerProblem PrivateAddress InsecureLink NotAFile UnsafeFile LiveStream " +
                "PasswordNeeded NotAllowed NoText NoSound",
            ErrorCode.entries.joinToString(" ")
        )
        assertEquals("AccessLost NotFound ReadOnly Full CannotWrite", FolderProblem.entries.joinToString(" "))
        assertEquals("SavedAsH264 StandardColors SmallerPicture", ResultNote.entries.joinToString(" "))
    }
}
