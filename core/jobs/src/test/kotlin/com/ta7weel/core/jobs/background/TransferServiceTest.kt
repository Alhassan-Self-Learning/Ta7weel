package com.ta7weel.core.jobs.background

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.content.ClipData
import android.content.Intent
import android.net.Network
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import android.os.PersistableBundle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.jobs.CountingOptions
import com.ta7weel.core.jobs.NetworkNeed
import com.ta7weel.core.jobs.TestPhone
import com.ta7weel.core.jobs.countingJob
import com.ta7weel.core.model.JobKind
import com.ta7weel.core.model.JobState
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/** What the transfer service does when Android starts and stops its runs. */
@RunWith(AndroidJUnit4::class)
@Config(application = OwnerApplication::class)
class TransferServiceTest {
    private val phone = TestPhone()
    private val service = Robolectric.buildService(TransferService::class.java).create().get()
    private val transfers = service.getSystemService(JobScheduler::class.java)
    private lateinit var id: String

    @Before
    fun startADownload() {
        ApplicationProvider.getApplicationContext<OwnerApplication>().phone = phone
        phone.hostsAvailable = false
        phone.startApp()
        id = phone.submit(countingJob(JobKind.Download, "a.mp4", CountingOptions(3600))).single()
        service.onBind(Intent())
    }

    @After
    fun close() = phone.close()

    @Test
    fun aStoppedRunPutsTheDownloadBackInTheQueue() {
        val run = run("first")
        service.onStartJob(run)
        waitFor(JobState.Running)
        assertEquals("Android has to start it again", true, service.onStopJob(run))
        waitFor(JobState.Queued)
    }

    /** Asking for a run while another one starts replaces it. Android can start the new one before it stops the old. */
    @Test
    fun stoppingAReplacedRunLeavesTheNewOneAlone() {
        val old = run("old")
        val new = run("new")
        service.onStartJob(old)
        service.onStartJob(new)
        waitFor(JobState.Running)
        service.onStopJob(old)
        waitFor(JobState.Running)
        service.onStopJob(new)
        waitFor(JobState.Queued)
    }

    /** Android would let the same job wait, for minutes at times, although mobile data is there. */
    @Test
    fun aLostNetworkAsksForANewRunAtOnce() {
        val run = run("on Wi-Fi")
        service.onStartJob(run)
        waitFor(JobState.Running)
        lose(run)
        assertEquals("Both the old and a new run were asked for", false, service.onStopJob(run))
        val next = checkNotNull(transfers.allPendingJobs.singleOrNull())
        assertEquals(NetworkNeed.Any.name, next.extras.getString(TransferService.NEED))
        assertNotEquals("on Wi-Fi", next.extras.getString(TransferService.RUN))
        waitFor(JobState.Queued)
    }

    /** In the background Android refuses a new one. Then the old one has to come back. */
    @Test
    fun aLostNetworkKeepsTheOldRunWhereANewOneIsRefused() {
        shadowOf(transfers).failOnJob(TRANSFER_JOB)
        val run = run("on Wi-Fi")
        service.onStartJob(run)
        waitFor(JobState.Running)
        lose(run)
        assertEquals(true, service.onStopJob(run))
        assertEquals(emptyList<JobInfo>(), transfers.allPendingJobs)
        waitFor(JobState.Queued)
    }

    /** Otherwise a song that was downloaded at night only becomes an MP3 in the morning. */
    @Test
    fun aRunAlsoConvertsWhatWasDownloaded() {
        service.onStartJob(run("first"))
        waitFor(JobState.Running)
        val song = phone.submit(countingJob(JobKind.Conversion, "a.mp3", CountingOptions(1))).single()
        assertEquals(true, TransferService.convertToo())
        waitFor(JobState.Done, song)
        waitFor(JobState.Running)
        val another = phone.submit(countingJob(JobKind.Conversion, "b.mp3", CountingOptions(1))).single()
        assertEquals(true, TransferService.convertToo())
        waitFor(JobState.Done, another)
    }

    @Test
    fun aRunWaitsForItsConversionsBeforeItEnds() {
        val run = run("first")
        service.onStartJob(run)
        waitFor(JobState.Running)
        val song = phone.submit(countingJob(JobKind.Conversion, "a.mp3", CountingOptions(3600))).single()
        assertEquals(true, TransferService.convertToo())
        waitFor(JobState.Running, song)
        runBlocking { phone.jobs.cancel(id) }
        waitFor(JobState.Cancelled)
        waitFor(JobState.Running, song)
        runBlocking { phone.jobs.cancel(song) }
        waitFor(JobState.Cancelled, song)
        waitUntil { !TransferService.convertToo() }
        assertEquals("It has ended", false, TransferService.convertToo())
    }

    @Test
    fun aStoppedRunPutsItsConversionsBackInTheQueue() {
        val run = run("first")
        service.onStartJob(run)
        waitFor(JobState.Running)
        val song = phone.submit(countingJob(JobKind.Conversion, "a.mp3", CountingOptions(3600))).single()
        assertEquals(true, TransferService.convertToo())
        waitFor(JobState.Running, song)
        service.onStopJob(run)
        waitFor(JobState.Queued, song)
        waitFor(JobState.Queued)
        assertEquals("The conversion needs another place now", false, TransferService.convertToo())
    }

    /**
     * The cleaner of a phone stops an app like this. Android calls that "by the user". Its own button in the list of
     * active apps ends the process and tells nobody, so a run that hears of it was never stopped with that one.
     */
    @Test
    fun aPhoneThatStopsTheAppDoesNotPauseTheDownload() {
        val run = run("first")
        service.onStartJob(run)
        waitFor(JobState.Running)
        phone.scheduled.clear()
        giveReason(run, JobParameters.STOP_REASON_USER)
        service.onStopJob(run)
        waitFor(JobState.Queued)
        // The app is still there, so it can ask for time again by itself.
        waitUntil { phone.scheduled.isNotEmpty() }
        assertEquals(JobKind.Download, phone.scheduled.first().first)
        assertEquals("The user should hear what helps", true, phone.jobs.needsBackgroundHelp.value)
    }

    private fun lose(run: JobParameters) = giveReason(run, JobParameters.STOP_REASON_CONSTRAINT_CONNECTIVITY)

    private fun giveReason(run: JobParameters, reason: Int) {
        ReflectionHelpers.callInstanceMethod<Unit>(
            run,
            "setStopReason",
            ClassParameter.from(Int::class.javaPrimitiveType, reason),
            ClassParameter.from(Int::class.javaPrimitiveType, 0),
            ClassParameter.from(String::class.java, "")
        )
    }

    private fun waitFor(state: JobState, job: String = id) {
        waitUntil { phone.job(job).state == state }
        assertEquals(state, phone.job(job).state)
    }

    private fun waitUntil(isTrue: () -> Boolean) {
        val end = System.nanoTime() + 5_000_000_000
        do {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        } while (!isTrue() && System.nanoTime() < end)
    }

    /** Only Android can make these, so there is no public way. */
    private fun run(name: String): JobParameters {
        val extras = PersistableBundle().apply {
            putString(TransferService.NEED, NetworkNeed.Any.name)
            putString(TransferService.RUN, name)
        }
        return ReflectionHelpers.callConstructor(
            JobParameters::class.java,
            ClassParameter.from(IBinder::class.java, Binder()),
            ClassParameter.from(String::class.java, null),
            ClassParameter.from(Int::class.javaPrimitiveType, TRANSFER_JOB),
            ClassParameter.from(PersistableBundle::class.java, extras),
            ClassParameter.from(Bundle::class.java, null),
            ClassParameter.from(ClipData::class.java, null),
            ClassParameter.from(Int::class.javaPrimitiveType, 0),
            ClassParameter.from(Boolean::class.javaPrimitiveType, false),
            ClassParameter.from(Boolean::class.javaPrimitiveType, true),
            ClassParameter.from(Boolean::class.javaPrimitiveType, false),
            ClassParameter.from(Array<Uri>::class.java, null),
            ClassParameter.from(Array<String>::class.java, null),
            ClassParameter.from(Network::class.java, null)
        )
    }
}
