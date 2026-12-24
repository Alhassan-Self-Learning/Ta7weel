package com.ta7weel.core.jobs.background

import android.app.Application
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import com.ta7weel.core.jobs.CountingOptions
import com.ta7weel.core.jobs.CountingWork
import com.ta7weel.core.jobs.JobSystem
import com.ta7weel.core.jobs.JobSystemOwner
import com.ta7weel.core.jobs.NetworkNeed
import com.ta7weel.core.jobs.NextRun
import com.ta7weel.core.jobs.TestPhone
import com.ta7weel.core.jobs.countingJob
import com.ta7weel.core.model.JobKind
import com.ta7weel.core.model.JobState
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Stands in for the application, which is the owner of the job system. */
class OwnerApplication :
    Application(),
    JobSystemOwner {
    lateinit var phone: Any
    override val jobSystem: JobSystem get() = (phone as TestPhone).jobs
}

/** What is asked of Android. Whether Android then does it is shown on the emulators. */
@RunWith(AndroidJUnit4::class)
@Config(application = OwnerApplication::class)
class AndroidHostsTest {
    private val application: OwnerApplication = ApplicationProvider.getApplicationContext()
    private val phone = TestPhone()
    private lateinit var hosts: AndroidHosts

    @Before
    fun prepare() {
        application.phone = phone
        WorkManagerTestInitHelper.initializeTestWorkManager(application)
        hosts = AndroidHosts(application)
    }

    @After
    fun close() = phone.close()

    private fun transfer(): JobInfo? =
        application.getSystemService(JobScheduler::class.java).allPendingJobs.singleOrNull { it.isUserInitiated }

    private fun work(name: String): WorkInfo? =
        WorkManager.getInstance(application).getWorkInfosForUniqueWork(name).get().lastOrNull()
            ?.takeIf { !it.state.isFinished }

    @Test
    fun downloadsUseATransferJobThatSurvivesARestart() {
        hosts.schedule(JobKind.Download, NextRun(NetworkNeed.Any))
        val job = checkNotNull(transfer())
        assertTrue(job.isPersisted)
        assertEquals("After a lost connection it waits too long", 10_000L, job.initialBackoffMillis)
        assertEquals(JobInfo.BACKOFF_POLICY_LINEAR, job.backoffPolicy)
        val network = checkNotNull(job.requiredNetwork)
        assertTrue(network.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))
        assertEquals(false, network.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))
        assertEquals(null, work("run-Download"))
    }

    @Test
    fun wifiOnlyIsAskedOfAndroid() {
        hosts.schedule(JobKind.Download, NextRun(NetworkNeed.Unmetered))
        val network = checkNotNull(transfer()?.requiredNetwork)
        assertTrue(network.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))
    }

    @Test
    fun conversionsUseOurServiceAndAreCheckedRegularly() {
        hosts.schedule(JobKind.Conversion, NextRun())
        assertEquals(ConversionService::class.java.name, shadowOf(application).nextStartedService.component?.className)
        assertEquals(null, work("run-Conversion"))
        assertEquals(WorkInfo.State.ENQUEUED, work("check-Conversion")?.state)
        hosts.allDone(JobKind.Conversion)
        assertEquals(null, work("check-Conversion"))
    }

    @Test
    fun aLaterTimeWakesAWorker() {
        hosts.schedule(JobKind.Download, NextRun(at = System.currentTimeMillis() + 600_000))
        assertEquals(null, transfer())
        assertTrue(checkNotNull(work("wake-Download")).initialDelayMillis > 500_000)
        hosts.standDown(JobKind.Download)
        assertEquals(null, work("wake-Download"))
    }

    @Test
    fun cleaningUpHappensDaily() {
        hosts.cleanUpRegularly()
        assertEquals(24 * 60 * 60 * 1000L, work("clean-up")?.periodicityInfo?.repeatIntervalMillis)
        assertEquals(NetworkType.NOT_REQUIRED, work("clean-up")?.constraints?.requiredNetworkType)
    }

    @Test
    fun aWorkerRunsTheWholeQueue() {
        phone.hostsAvailable = false
        phone.startApp()
        val job = countingJob(JobKind.Download, "a.mp4", CountingOptions(2))
        val ids = phone.submit(job, job)
        val worker = TestListenableWorkerBuilder<QueueWorker>(application)
            .setInputData(workDataOf(QueueWorker.KIND to JobKind.Download.name))
            .build()
        runBlocking { worker.doWork() }
        assertEquals(listOf(JobState.Done, JobState.Done), ids.map { phone.job(it).state })
        assertEquals(CountingWork.expected(2), phone.sharedFiles().values.first())
    }
}
