package com.ta7weel.core.jobs

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.database.JobEntity
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.JobKind
import com.ta7weel.core.model.JobState
import java.io.File
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** A download only pauses when the user wants it, or when nothing else is left. See docs/decisions/0025. */
@RunWith(AndroidJUnit4::class)
class SteadyDownloadsTest {
    /** Fails as often as the test says, and then succeeds. */
    private class Unlucky(
        @Volatile var failures: Int,
        private val isPassing: Boolean = true,
        private val after: Duration? = null
    ) : JobWork {
        @Volatile
        var runs = 0

        override fun handles(job: JobEntity) = true

        override suspend fun run(task: JobTask): List<ProducedFile> {
            runs++
            if (failures-- > 0) {
                val code = ErrorCode.ServerProblem
                throw RetryLater(code, "No answer", after, canContinue = true, isPassing = isPassing)
            }
            val file = File(task.folder.directory, "part").apply { writeText("x") }
            return listOf(ProducedFile(file, FileFormat.Mp4))
        }
    }

    private var phone = TestPhone()

    private fun use(work: JobWork, firstRetry: Duration = 2.milliseconds) {
        phone.close()
        val timing = Timing(saveProgressEvery = 20.milliseconds, firstRetry = firstRetry, longestRetry = firstRetry * 4)
        phone = TestPhone(setOf(work), timing).apply { startApp() }
    }

    @After
    fun close() = phone.close()

    private fun download(seconds: Int = 1) = countingJob(JobKind.Download, "a.mp4", CountingOptions(seconds))

    private fun waitUntilItWaits(id: String) = runBlocking {
        phone.within(10.seconds) { phone.job(id).run { state == JobState.Waiting && retryAt != null } }
    }

    @Test
    fun aLongTimeWithoutAnAnswerDoesNotPauseIt() {
        val work = Unlucky(failures = 30)
        use(work)
        val (id) = phone.submit(download())
        assertEquals(30, phone.waitFor(id, JobState.Done).attempt)
    }

    @Test
    fun theTriesOfADownloadLastForHoursAndKeepItsBackgroundTime() {
        val timing = Timing()
        val waits = (0 until QueueRunner.MAX_PATIENT_RETRIES).map { QueueRunner.retryDelay(it, timing, 0.5) }
        assertTrue("Only ${waits.reduce(Duration::plus)}", waits.reduce(Duration::plus) > 2.5.hours)
        assertEquals(5.minutes, waits.max())
        assertTrue(QueueRunner.retryDelay(1_000, timing, 1.0) < timing.stayFor)
    }

    @Test
    fun aDownloadThatGaveUpGoesOnWhenTheAppIsOpened() {
        val work = Unlucky(failures = 41)
        use(work)
        val (id) = phone.submit(download())
        assertEquals(ErrorCode.ServerProblem, phone.waitFor(id, JobState.Paused).errorCode)
        assertEquals(41, work.runs)
        phone.jobs.onAppVisible()
        phone.waitFor(id, JobState.Done)
    }

    @Test
    fun whatTheUserPausedStaysPausedWhenTheAppIsOpened() {
        use(CountingWork(stepMillis = 5))
        val (id) = phone.submit(download(seconds = 60))
        phone.waitForPercent(id, 5, 60)
        runBlocking { phone.jobs.pause(id) }
        phone.jobs.onAppVisible()
        Thread.sleep(300)
        assertEquals(JobState.Paused, phone.job(id).state)
    }

    @Test
    fun anotherNetworkEndsTheWait() {
        // As in the app, where no wait is longer than the queue stays open. See the test of the tries above.
        use(Unlucky(failures = 1), firstRetry = 5.minutes)
        val (id) = phone.submit(download())
        waitUntilItWaits(id)
        phone.conditions.value = Conditions(NetworkState.Metered, tooHot = false, connection = 7)
        phone.waitFor(id, JobState.Done)
    }

    @Test
    fun aSiteThatNamedATimeIsLeftAloneUntilThen() {
        use(Unlucky(failures = 1, after = 6.minutes))
        val (id) = phone.submit(download())
        waitUntilItWaits(id)
        phone.conditions.value = Conditions(NetworkState.Metered, tooHot = false, connection = 7)
        phone.jobs.onAppVisible()
        Thread.sleep(300)
        assertNotNull(phone.job(id).retryAt)
        // The user can still decide otherwise.
        runBlocking { phone.jobs.resume(id) }
        phone.waitFor(id, JobState.Done)
    }

    @Test
    fun aDownloadGoesOnAsSoonAsTheNetworkIsBackWhileTheAppIsOpen() {
        use(CountingWork(stepMillis = 5))
        phone.jobs.onAppVisible()
        val (id) = phone.submit(download(seconds = 40))
        phone.waitForPercent(id, 20, 40)
        phone.conditions.value = Conditions(NetworkState.None, tooHot = false)
        phone.waitFor(id, JobState.Waiting)
        phone.waitForHosts()
        // Nobody opens the app again, and Android has not started anything yet.
        phone.conditions.value = Conditions(NetworkState.Metered, tooHot = false, connection = 7)
        phone.waitFor(id, JobState.Done)
    }

    /** Android would replace a transfer that is just starting. */
    @Test
    fun openingTheAppAsksForBackgroundTimeOnceForEachNetwork() {
        phone.hostsAvailable = false
        phone.startApp()
        phone.submit(download())
        phone.scheduled.clear()
        fun requests() = phone.scheduled.count { it.first == JobKind.Download }
        phone.jobs.onAppVisible()
        Thread.sleep(500)
        assertEquals(1, requests())
        phone.conditions.value = Conditions(NetworkState.Metered, tooHot = false, connection = 7)
        runBlocking { phone.within(5.seconds) { requests() == 2 } }
        phone.jobs.onAppHidden()
        phone.conditions.value = Conditions(NetworkState.Unmetered, tooHot = false, connection = 8)
        Thread.sleep(300)
        assertEquals("Nobody looks, and Android would refuse", 2, requests())
    }

    @Test
    fun aPhoneThatKeepsStoppingTheAppOnlyMakesItSlower() {
        phone.close()
        val timing = Timing(saveProgressEvery = 5.milliseconds, realProgress = 90)
        phone = TestPhone(setOf(CountingWork(stepMillis = 2)), timing).apply { startApp() }
        val (id) = phone.submit(download(seconds = 200))
        repeat(6) { round ->
            phone.waitForPercent(id, 12 * (round + 1), 200)
            phone.restartApp()
        }
        assertEquals(
            CountingWork.expected(200),
            phone.waitFor(id, JobState.Done).let {
                phone.sharedFiles().values.single()
            }
        )
    }

    /** Then it could be the download itself that brings the app down. */
    @Test
    fun withoutAnyProgressItStillAsksAfterThreeTimes() {
        phone.close()
        val timing = Timing(saveProgressEvery = 5.milliseconds, realProgress = Long.MAX_VALUE)
        phone = TestPhone(setOf(CountingWork(stepMillis = 5)), timing).apply { startApp() }
        val (id) = phone.submit(download(seconds = 60))
        repeat(3) { round ->
            phone.waitForPercent(id, 5 * (round + 1), 60)
            phone.restartApp()
        }
        assertEquals(ErrorCode.StoppedByPhone, phone.waitFor(id, JobState.Paused).errorCode)
        phone.jobs.onAppVisible()
        Thread.sleep(200)
        assertEquals(JobState.Paused, phone.job(id).state)
    }
}
