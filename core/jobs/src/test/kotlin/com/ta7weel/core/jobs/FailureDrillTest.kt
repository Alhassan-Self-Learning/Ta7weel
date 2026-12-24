package com.ta7weel.core.jobs

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.JobKind
import com.ta7weel.core.model.JobState
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The six failure drills of the blueprint, with jobs that count. Each has to end in a correct state, with no file
 * lost and none half written. The emulator repeats them with the real app: see .github/scripts/job_drills.py
 */
@RunWith(AndroidJUnit4::class)
class FailureDrillTest {
    private val phone = TestPhone().apply { startApp() }

    @After
    fun close() = phone.close()

    private fun conversion(seconds: Int = 10) = countingJob(JobKind.Conversion, "a.mkv", CountingOptions(seconds))

    private fun download(seconds: Int = 10) = countingJob(JobKind.Download, "a.mp4", CountingOptions(seconds))

    private fun assertComplete(id: String, seconds: Int = 10) {
        phone.waitFor(id, JobState.Done)
        assertEquals(mapOf("a.txt" to CountingWork.expected(seconds)), phone.sharedFiles())
        runBlocking { phone.within(5.seconds) { phone.stagingFiles().isEmpty() } }
    }

    // 1. Kill the app at 10%, 50% and 99% of a job.

    @Test
    fun killedAtTenPercent() = killAt(10)

    @Test
    fun killedAtHalf() = killAt(50)

    @Test
    fun killedAtNinetyNinePercent() = killAt(99)

    private fun killAt(percent: Int) = JobKind.entries.forEach { kind ->
        val (id) = phone.submit(if (kind == JobKind.Conversion) conversion() else download())
        phone.waitForPercent(id, percent, 10)
        phone.kill()
        assertEquals("A partial file is visible", emptyMap<String, String>(), phone.sharedFiles())
        phone.restartApp()
        assertComplete(id)
        assertTrue("The app does not know that it was stopped", phone.jobs.needsBackgroundHelp.value)
        phone.shared.listFiles()?.forEach { it.delete() }
    }

    @Test
    fun killedWhileTheResultIsSaved() {
        phone.publishDelay = { delay(20) }
        val (id) = phone.submit(conversion())
        phone.waitFor(id, JobState.Verifying)
        Thread.sleep(50)
        phone.kill()
        assertTrue("Only a hidden file may be there", phone.sharedFiles().keys.all { it.startsWith(".") })
        phone.publishDelay = {}
        phone.restartApp()
        phone.waitFor(id, JobState.Done)
        runBlocking { phone.within(5.seconds) { phone.sharedFiles().keys == setOf("a.txt") } }
        assertComplete(id)
    }

    @Test
    fun aJobThatIsKilledAgainAndAgainStopsAndAsks() {
        val (id) = phone.submit(conversion(seconds = 60))
        repeat(3) { round ->
            phone.waitForPercent(id, 5 * (round + 1), 60)
            phone.restartApp()
        }
        val paused = phone.waitFor(id, JobState.Paused)
        assertEquals(ErrorCode.StoppedByPhone, paused.errorCode)
        runBlocking { phone.jobs.resume(id) }
        assertComplete(id, seconds = 60)
    }

    // 2. Switch from Wi-Fi to mobile data, then turn on flight mode.

    @Test
    fun theNetworkChangesAndGoesAway() {
        val (id) = phone.submit(download(seconds = 40))
        phone.waitForPercent(id, 20, 40)
        phone.conditions.value = Conditions(NetworkState.Metered, tooHot = false)
        phone.waitForPercent(id, 40, 40)
        assertEquals("Mobile data is allowed", JobState.Running, phone.job(id).state)
        phone.conditions.value = Conditions(NetworkState.None, tooHot = false)
        assertEquals(ErrorCode.NoConnection, phone.waitFor(id, JobState.Waiting).errorCode)
        phone.waitForHosts()
        assertEquals(JobKind.Download to NextRun(NetworkNeed.Any), phone.scheduled.last())
        assertEquals(emptyMap<String, String>(), phone.sharedFiles())
        // Android starts the host again when the network is back.
        phone.conditions.value = Conditions(NetworkState.Metered, tooHot = false)
        phone.jobs.onAppVisible()
        assertComplete(id, seconds = 40)
    }

    /** Android tells its own scheduler first, and the app a moment later. */
    @Test
    fun androidStopsTheDownloadBeforeTheAppKnowsThatTheNetworkIsGone() {
        val (id) = phone.submit(download(seconds = 40))
        phone.waitForPercent(id, 20, 40)
        phone.stopHosts(HostStop.System)
        phone.waitForHosts()
        assertEquals(JobState.Queued, phone.waitFor(id, JobState.Queued).state)
        phone.conditions.value = Conditions(NetworkState.None, tooHot = false)
        assertEquals(ErrorCode.NoConnection, phone.waitFor(id, JobState.Waiting).errorCode)
        phone.conditions.value = Conditions(NetworkState.Metered, tooHot = false)
        phone.jobs.onAppVisible()
        assertComplete(id, seconds = 40)
    }

    // 3. Fill the storage during a job.

    @Test
    fun theStorageFillsUp() {
        val (id) = phone.submit(conversion(seconds = 40))
        phone.waitForPercent(id, 20, 40)
        phone.freeBytes = 0
        assertEquals(ErrorCode.NotEnoughSpace, phone.waitFor(id, JobState.Failed).errorCode)
        assertEquals(emptyMap<String, String>(), phone.sharedFiles())
        runBlocking { phone.within(5.seconds) { phone.stagingFiles().isEmpty() } }
        phone.freeBytes = Long.MAX_VALUE / 2
        runBlocking { phone.jobs.retry(id) }
        assertComplete(id, seconds = 40)
    }

    // 4. Restart the phone with jobs in the queue.

    @Test
    fun thePhoneRestartsWithJobsInTheQueue() {
        val ids = phone.submit(conversion(), conversion(), download())
        phone.waitForPercent(ids[0], 50, 10)
        phone.kill()
        // Nothing runs until Android gives the app some time.
        phone.hostsAvailable = false
        phone.restartApp()
        phone.waitFor(ids[0], JobState.Queued)
        assertEquals(JobState.Queued, phone.job(ids[1]).state)
        phone.hostsAvailable = true
        phone.jobs.onAppVisible()
        ids.forEach { phone.waitFor(it, JobState.Done) }
        assertEquals(3, phone.sharedFiles().size)
        phone.sharedFiles().values.forEach { assertEquals(CountingWork.expected(10), it) }
    }

    @Test
    fun theStorageComesLaterThanTheAppAfterARestart() {
        val inputs = listOf("content://org.example/1", "content://org.example/2")
        val ids = phone.submit(*inputs.map { conversion().copy(inputUri = Uri.parse(it)) }.toTypedArray())
        phone.waitForPercent(ids[0], 50, 10)
        phone.kill()
        phone.storageIsThere.value = false
        phone.goneInputs += inputs
        phone.restartApp()
        phone.jobs.onAppVisible()
        Thread.sleep(300)
        assertTrue("Nothing is gone, only not there yet", phone.all().none { it.state == JobState.Paused })
        phone.goneInputs -= inputs.toSet()
        phone.storageIsThere.value = true
        ids.forEach { phone.waitFor(it, JobState.Done) }
        phone.sharedFiles().values.forEach { assertEquals(CountingWork.expected(10), it) }
    }

    // 5. Remove access to the chosen folder, or delete the input, during a job.
    // PublisherTest and RealFolderTest in :core:files cover the folder, because only a phone has one.

    @Test
    fun theInputDisappearsWhileTheJobWaitsForItsTurn() {
        val input = "content://org.example/1"
        val (first, second) = phone.submit(conversion(), conversion().copy(inputUri = Uri.parse(input)))
        phone.goneInputs += input
        phone.waitFor(first, JobState.Done)
        assertEquals(ErrorCode.InputUnreadable, phone.waitFor(second, JobState.Paused).errorCode)
        assertEquals(1, phone.sharedFiles().size)
        // The card is back in the phone.
        phone.goneInputs -= input
        runBlocking { phone.jobs.resume(second) }
        phone.waitFor(second, JobState.Done)
    }

    @Test
    fun theInputIsGoneAfterTheAppWasKilled() {
        val input = "content://org.example/1"
        val (id) = phone.submit(conversion().copy(inputUri = Uri.parse(input)))
        phone.waitForPercent(id, 50, 10)
        phone.goneInputs += input
        phone.restartApp()
        assertEquals(ErrorCode.InputUnreadable, phone.waitFor(id, JobState.Paused).errorCode)
        assertEquals(emptyMap<String, String>(), phone.sharedFiles())
    }

    // 6. Reach the six-hour background limit.

    @Test
    fun theSixHoursAreUsedUp() {
        val ids = phone.submit(conversion(seconds = 40), conversion(seconds = 1))
        phone.waitForPercent(ids[0], 20, 40)
        phone.stopHosts(HostStop.TimeLimit)
        assertEquals(ErrorCode.TimeLimit, phone.waitFor(ids[0], JobState.Paused).errorCode)
        phone.waitForHosts()
        assertEquals("Nothing may start again by itself", listOf(JobKind.Conversion), phone.stoodDown.distinct())
        assertEquals(JobState.Queued, phone.job(ids[1]).state)
        assertFalse("This is not the phone's battery manager", phone.jobs.needsBackgroundHelp.value)
        // Opening the app gives new time.
        phone.stopHosts(HostStop.System)
        phone.jobs.onAppVisible()
        ids.forEach { phone.waitFor(it, JobState.Done) }
        assertTrue(CountingWork.expected(40) in phone.sharedFiles().values)
    }

    @Test
    fun androidTakesTheTimeBackAndGivesItAgain() {
        val (id) = phone.submit(conversion(seconds = 40))
        phone.waitForPercent(id, 20, 40)
        phone.stopHosts(HostStop.System)
        phone.waitForHosts()
        assertEquals(JobState.Queued to 0, phone.job(id).run { state to interruptions })
        phone.jobs.onAppVisible()
        assertComplete(id, seconds = 40)
    }
}
