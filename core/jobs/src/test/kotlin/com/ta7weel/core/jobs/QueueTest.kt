package com.ta7weel.core.jobs

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.database.JobEntity
import com.ta7weel.core.database.OutputEntity
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.JobKind
import com.ta7weel.core.model.JobState
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class QueueTest {
    private var phone = TestPhone().apply { startApp() }

    @After
    fun close() = phone.close()

    private fun use(vararg works: JobWork) {
        phone.close()
        phone = TestPhone(works.toSet()).apply { startApp() }
    }

    private fun conversion(
        name: String = "a.mkv",
        seconds: Int = 2,
        options: CountingOptions = CountingOptions(seconds)
    ) = countingJob(JobKind.Conversion, name, options)

    private fun download(name: String = "a.mp4", seconds: Int = 2) =
        countingJob(JobKind.Download, name, CountingOptions(seconds))

    /** Stays busy until it is told to end, and remembers which jobs ran together. */
    private class Watched : JobWork {
        val started = CopyOnWriteArrayList<String>()
        val running = CopyOnWriteArrayList<String>()

        @Volatile
        var mayEnd = false

        override fun handles(job: JobEntity) = true

        override suspend fun run(task: JobTask): List<ProducedFile> {
            started += task.job.inputName
            running += task.job.inputName
            try {
                while (!mayEnd) delay(2)
            } finally {
                running -= task.job.inputName
            }
            val file = task.folder.newFile(FileFormat.Txt).apply { writeText("x") }
            return listOf(ProducedFile(file, FileFormat.Txt))
        }
    }

    private fun Watched.waitUntilRunning(vararg names: String) = runBlocking {
        phone.within(10.seconds) { running.toSet() == names.toSet() }
        delay(100)
        assertEquals(names.toSet(), running.toSet())
    }

    @Test
    fun aJobRunsToTheEndAndItsFileIsComplete() {
        val (id) = phone.submit(conversion("Lecture.mkv", seconds = 3))
        val job = phone.waitFor(id, JobState.Done)
        assertEquals(mapOf("Lecture.txt" to CountingWork.expected(3)), phone.sharedFiles())
        assertTrue(checkNotNull(job.finishedAt) >= checkNotNull(job.startedAt))
        val output = runBlocking { phone.database.outputs().findFor(id) }.single()
        assertEquals("Lecture.txt" to "Download/Ta7weel", output.name to output.folder)
        runBlocking { phone.within(5.seconds) { phone.stagingFiles().isEmpty() } }
    }

    /**
     * Whoever shows the list may offer to open the file as soon as the job is done.
     *
     * Writes what the end of a job writes, in the same order but many times in a row, to meet every reader
     * half-way.
     */
    @Test
    fun aFinishedJobIsNeverShownWithoutItsFile() = runBlocking {
        val early = CopyOnWriteArrayList<String>()
        val watching = launch(Dispatchers.Default) {
            phone.jobs.jobs.collect { all ->
                early += all.filter { it.job.state == JobState.Done && it.outputs.isEmpty() }.map { it.job.id }
            }
        }
        val ids = List(300) { "job-$it" }
        phone.database.jobs().insert(
            ids.map { JobEntity(it, null, JobKind.Conversion, JobState.Verifying, 0, null, it, null, "", 0, null, 0) }
        )
        ids.forEach { id ->
            phone.database.outputs().insert(
                OutputEntity("file-$id", id, "file:///$id", id, "text/plain", 1, createdAt = 0)
            )
            phone.database.jobs().changeState(id, JobState.Verifying, JobState.Done)
        }
        phone.jobs.jobs.first { all -> all.count { it.outputs.isNotEmpty() } == ids.size }
        watching.cancelAndJoin()
        assertEquals(emptyList<String>(), early.distinct())
    }

    @Test
    fun oneVideoAtATimeButTwoPicturesTogether() {
        val work = Watched()
        use(work)
        fun picture(name: String) = conversion(name).copy(targetFormat = FileFormat.Png)
        phone.submit(conversion("1.mkv"), picture("2.jpg"), picture("3.jpg"), picture("4.jpg"), conversion("5.mkv"))
        work.waitUntilRunning("1.mkv")
        runBlocking { phone.jobs.cancel(phone.all().first { it.inputName == "1.mkv" }.id) }
        work.waitUntilRunning("2.jpg", "3.jpg")
        runBlocking { phone.jobs.cancel(phone.all().first { it.inputName == "2.jpg" }.id) }
        work.waitUntilRunning("3.jpg", "4.jpg")
    }

    @Test
    fun theSettingLimitsDownloadsAndTakesEffectAtOnce() {
        val work = Watched()
        use(work)
        phone.submit(download("1.mp4"), download("2.mp4"), download("3.mp4"), download("4.mp4"))
        work.waitUntilRunning("1.mp4", "2.mp4")
        phone.settings.value = JobSettings(parallelDownloads = 3)
        work.waitUntilRunning("1.mp4", "2.mp4", "3.mp4")
    }

    @Test
    fun conversionsAndDownloadsDoNotWaitForEachOther() {
        val work = Watched()
        use(work)
        phone.submit(conversion("1.mkv"), download("2.mp4"))
        work.waitUntilRunning("1.mkv", "2.mp4")
    }

    @Test
    fun aHigherPriorityRunsFirst() {
        val work = Watched()
        use(work)
        phone.hostsAvailable = false
        phone.submit(conversion("late.mkv"))
        phone.submit(conversion("urgent.mkv").copy(priority = 1))
        phone.hostsAvailable = true
        phone.jobs.onAppVisible()
        work.waitUntilRunning("urgent.mkv")
    }

    @Test
    fun oneFailureNeverStopsTheRest() {
        val broken = conversion("2.jpg", options = CountingOptions(1, failWith = ErrorCode.DamagedFile))
        val ids = phone.submit(conversion("1.mkv"), broken, conversion("3.mkv"))
        assertEquals(JobState.Done, phone.waitFor(ids[2], JobState.Done).state)
        assertEquals(JobState.Done, phone.job(ids[0]).state)
        assertEquals(JobState.Failed to ErrorCode.DamagedFile, phone.job(ids[1]).run { state to errorCode })
        runBlocking { phone.within(5.seconds) { phone.stagingFiles().isEmpty() } }
    }

    @Test
    fun aJobNobodyCanDoFailsClearly() {
        val (id) = phone.submit(conversion().copy(options = "{}"))
        assertEquals(ErrorCode.UnsupportedFormat, phone.waitFor(id, JobState.Failed).errorCode)
    }

    @Test
    fun anUnexpectedErrorEndsOnlyItsJob() {
        val crashing = object : JobWork {
            override fun handles(job: JobEntity) = job.inputName == "crash.mkv"

            override suspend fun run(task: JobTask) = error("A bug")
        }
        val stuck = object : JobWork {
            override fun handles(job: JobEntity) = job.inputName == "timeout.mkv"

            // Looks like a cancellation from the outside.
            override suspend fun run(task: JobTask) =
                withTimeout(1.milliseconds) { delay(1.minutes) }.let { listOf<ProducedFile>() }
        }
        use(crashing, stuck, CountingWork(stepMillis = 1))
        val ids = phone.submit(conversion("crash.mkv"), conversion("timeout.mkv"), conversion("good.mkv"))
        phone.waitFor(ids[2], JobState.Done)
        assertEquals(ErrorCode.Unknown, phone.waitFor(ids[0], JobState.Failed).errorCode)
        assertEquals(ErrorCode.Unknown, phone.waitFor(ids[1], JobState.Failed).errorCode)
    }

    @Test
    fun aFailedTryIsRepeatedLaterAndGoesOn() {
        val (id) = phone.submit(conversion("a.mkv", options = CountingOptions(2, failingTries = 3)))
        val job = phone.waitFor(id, JobState.Done)
        assertEquals(3, job.attempt)
        assertEquals(CountingWork.expected(2), phone.sharedFiles().values.single())
    }

    @Test
    fun itGivesUpAfterFiveRepeatsAndTheUserCanStartAgain() {
        val (id) = phone.submit(conversion("a.mkv", options = CountingOptions(1, failingTries = 99)))
        val failed = phone.waitFor(id, JobState.Failed)
        assertEquals(5 to ErrorCode.NoConnection, failed.attempt to failed.errorCode)
        runBlocking { phone.jobs.retry(id) }
        assertEquals(5, phone.waitFor(id, JobState.Failed).attempt)
    }

    @Test
    fun theWaitDoublesWithSomeChanceAndHasALimit() {
        val timing = Timing()
        val waits = (0..5).map { QueueRunner.retryDelay(it, timing, 0.5) }
        assertEquals(listOf(10, 20, 40, 80, 160, 300).map { it.seconds }, waits)
        assertEquals(7.5.seconds, QueueRunner.retryDelay(0, timing, 0.0))
        assertEquals(12.5.seconds, QueueRunner.retryDelay(0, timing, 1.0))
    }

    @Test
    fun aLongWaitGivesTheBackgroundTimeBack() {
        val later = object : JobWork {
            override fun handles(job: JobEntity) = true

            override suspend fun run(task: JobTask) = throw RetryLater(ErrorCode.NoConnection, "Busy", after = 1.hours)
        }
        use(later)
        val (id) = phone.submit(download())
        phone.waitFor(id, JobState.Waiting)
        phone.waitForHosts()
        val (_, next) = phone.scheduled.last()
        assertNull(next.network)
        assertEquals(phone.job(id).retryAt, next.at)
    }

    @Test
    fun wifiOnlyHoldsADownloadUntilTheUserAllowsMobileData() {
        phone.settings.value = JobSettings(wifiOnly = true)
        phone.conditions.value = Conditions(NetworkState.Metered, tooHot = false)
        val ids = phone.submit(download("1.mp4"), download("2.mp4"))
        ids.forEach { assertEquals(ErrorCode.WaitingForWifi, phone.waitFor(it, JobState.Waiting).errorCode) }
        assertEquals(NetworkNeed.Unmetered, phone.scheduled.last().second.network)
        runBlocking { phone.jobs.useAnyNetwork(ids[0]) }
        phone.waitFor(ids[0], JobState.Done)
        assertEquals(JobState.Waiting, phone.job(ids[1]).state)
        phone.waitForHosts()
        assertEquals("Only Wi-Fi helps the other one", NetworkNeed.Unmetered, phone.scheduled.last().second.network)
    }

    @Test
    fun heatStopsConversionsUntilThePhoneHasCooledDown() {
        val ids = phone.submit(conversion("a.mkv", seconds = 20), download("b.mp4", seconds = 10))
        phone.waitForPercent(ids[0], 10, 20)
        phone.conditions.value = Conditions(NetworkState.Unmetered, tooHot = true)
        assertEquals(ErrorCode.TooHot, phone.waitFor(ids[0], JobState.Waiting).errorCode)
        phone.waitFor(ids[1], JobState.Done)
        assertEquals(JobState.Waiting, phone.job(ids[0]).state)
        phone.conditions.value = Conditions(NetworkState.Unmetered, tooHot = false)
        phone.waitFor(ids[0], JobState.Done)
        assertEquals(CountingWork.expected(20), phone.sharedFiles()["a.txt"])
    }

    @Test
    fun pauseAndResumeGoOnWhereItStopped() {
        val (id) = phone.submit(conversion("a.mkv", seconds = 10))
        phone.waitForPercent(id, 30, 10)
        runBlocking { phone.jobs.pause(id) }
        val paused = phone.job(id)
        assertEquals(JobState.Paused to null, paused.state to paused.errorCode)
        val progress = runBlocking { phone.database.jobs().findProgress(id) }
        assertTrue("$progress", checkNotNull(progress?.percent) in 25..99)
        val size = phone.stagingRoot.resolve("$id/count.txt").length()
        Thread.sleep(100)
        assertEquals("It went on while paused", size, phone.stagingRoot.resolve("$id/count.txt").length())
        runBlocking { phone.jobs.resume(id) }
        phone.waitFor(id, JobState.Done)
        assertEquals(CountingWork.expected(10), phone.sharedFiles()["a.txt"])
    }

    @Test
    fun cancelStopsWithinTwoSecondsAndLeavesStagingEmpty() {
        val ids = phone.submit(conversion("a.mkv", seconds = 60), conversion("b.mkv", seconds = 60))
        phone.waitForPercent(ids[0], 5, 60)
        val took = measureTime { runBlocking { phone.jobs.cancelAll(JobKind.Conversion) } }
        assertTrue("It took $took", took < 2.seconds)
        assertEquals(emptyList<String>(), phone.stagingFiles())
        ids.forEach { assertEquals(JobState.Cancelled, phone.job(it).state) }
        Thread.sleep(100)
        assertEquals("Something was still writing", emptyList<String>(), phone.stagingFiles())
        assertEquals(emptyMap<String, String>(), phone.sharedFiles())
    }

    @Test
    fun aJobThatStartsWhileItIsCancelledLeavesNothingBehind() {
        repeat(150) { round ->
            // The end of the first lets the second begin, while that one is cancelled as well.
            val ids = phone.submit(conversion("a.mkv", seconds = 60), conversion("b.mkv", seconds = 60))
            phone.waitFor(ids[0], JobState.Running)
            runBlocking { phone.jobs.cancelAll(JobKind.Conversion) }
            assertEquals("Round $round", emptyList<String>(), phone.stagingFiles())
        }
    }

    @Test
    fun workThatIgnoresCancelStillLeavesNothingBehind() {
        val ended = AtomicBoolean()
        val stubborn = object : JobWork {
            override fun handles(job: JobEntity) = true

            override suspend fun run(task: JobTask): List<ProducedFile> {
                val file = task.folder.newFile(FileFormat.Txt)
                repeat(30) {
                    Thread.sleep(100)
                    file.apply { parentFile?.mkdirs() }.appendText("x")
                }
                ended.set(true)
                return listOf(ProducedFile(file, FileFormat.Txt))
            }
        }
        use(stubborn)
        val (id) = phone.submit(conversion())
        runBlocking { phone.within(5.seconds) { phone.stagingFiles().size > 1 } }
        runBlocking { phone.jobs.cancel(id) }
        assertEquals(JobState.Cancelled, phone.job(id).state)
        runBlocking { phone.within(5.seconds) { ended.get() && phone.stagingFiles().isEmpty() } }
        Thread.sleep(200)
        assertEquals(emptyList<String>(), phone.stagingFiles())
        assertEquals(emptyMap<String, String>(), phone.sharedFiles())
    }

    @Test
    fun cancellingWhileTheResultIsSavedTakesItBack() {
        phone.publishDelay = { delay(20) }
        val (id) = phone.submit(conversion("a.mkv", seconds = 10))
        phone.waitFor(id, JobState.Verifying)
        runBlocking { phone.jobs.cancel(id) }
        assertEquals(JobState.Cancelled, phone.job(id).state)
        assertEquals(emptyMap<String, String>(), phone.sharedFiles())
        assertEquals(emptyList<String>(), phone.stagingFiles())
        assertEquals(emptyList<Any>(), runBlocking { phone.database.outputs().findFor(id) })
    }

    @Test
    fun aCancelledJobCanStartAgain() {
        val (id) = phone.submit(conversion("a.mkv", seconds = 5))
        phone.waitForPercent(id, 20, 5)
        runBlocking { phone.jobs.cancel(id) }
        runBlocking { phone.jobs.retry(id) }
        phone.waitFor(id, JobState.Done)
        assertEquals(CountingWork.expected(5), phone.sharedFiles()["a.txt"])
    }

    @Test
    fun jobsAddedAllTheTimeAreNeverForgotten() {
        val ids = (1..40).flatMap {
            Thread.sleep((it % 5).toLong())
            phone.submit(
                conversion(
                    "$it.mp3",
                    options = CountingOptions(0)
                ).copy(options = CountingOptions(1).toJson(), targetFormat = FileFormat.Mp3)
            )
        }
        ids.forEach { phone.waitFor(it, JobState.Done) }
        assertEquals(40, phone.sharedFiles().size)
    }
}
