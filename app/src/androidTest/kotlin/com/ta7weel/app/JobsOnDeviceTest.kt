package com.ta7weel.app

import android.app.NotificationManager
import android.content.ComponentName
import android.net.Uri
import android.os.Build
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.jobs.CountingOptions
import com.ta7weel.core.jobs.CountingWork
import com.ta7weel.core.jobs.JobSnapshot
import com.ta7weel.core.jobs.countingJob
import com.ta7weel.core.model.JobKind
import com.ta7weel.core.model.JobState
import java.io.File
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The real job system, with the services, workers and notifications of this version of Android. */
@RunWith(AndroidJUnit4::class)
class JobsOnDeviceTest {
    private val application = ApplicationProvider.getApplicationContext<Ta7weelApplication>()
    private val jobs = application.jobSystem
    private val notifications = application.getSystemService(NotificationManager::class.java)
    private val staging = File(application.filesDir, "staging")

    /** Some hosts can only start while the app is visible, as when a user starts a job. */
    private lateinit var app: ActivityScenario<MainActivity>

    @Before
    fun open() {
        app = ActivityScenario.launch(MainActivity::class.java)
    }

    @After
    fun close() = app.close()

    private suspend fun start(kind: JobKind, seconds: Int): String {
        val batch = jobs.submit("Device test", listOf(countingJob(kind, "device.mkv", CountingOptions(seconds))))
        return jobs.jobs.first { all -> all.any { it.job.batchId == batch } }.first { it.job.batchId == batch }.job.id
    }

    private suspend fun waitFor(id: String, within: Duration, condition: (JobSnapshot) -> Boolean): JobSnapshot =
        withTimeout(within) {
            jobs.jobs.first { all -> all.any { it.job.id == id && condition(it) } }.first { it.job.id == id }
        }

    private fun runsToTheEnd(kind: JobKind) = runBlocking {
        val id = start(kind, seconds = 5)
        val done = waitFor(id, 2.minutes) { it.job.state in setOf(JobState.Done, JobState.Failed, JobState.Paused) }
        assertEquals("${done.job}", JobState.Done, done.job.state)
        val file = Uri.parse(done.outputs.single().uri)
        val text = application.contentResolver.openInputStream(file)?.use { it.readBytes().decodeToString() }
        assertEquals(CountingWork.expected(5), text)
        application.contentResolver.delete(file, null, null)
        withTimeout(5.seconds) { while (File(staging, id).exists()) delay(50) }
    }

    @Test
    fun aConversionRunsToTheEnd() = runsToTheEnd(JobKind.Conversion)

    @Test
    fun aDownloadRunsToTheEnd() = runsToTheEnd(JobKind.Download)

    /** From Android 13 a new app may not post notifications, and nobody has allowed it here. */
    @Test
    fun jobsRunWithoutThePermissionForNotifications() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
        assertFalse(notifications.areNotificationsEnabled())
        JobKind.entries.forEach(::runsToTheEnd)
    }

    @Test
    fun cancelStopsWithinTwoSecondsAndLeavesNothing() = runBlocking {
        JobKind.entries.forEach { kind ->
            val id = start(kind, seconds = 600)
            waitFor(id, 1.minutes) { it.job.state == JobState.Running && (it.progress?.bytesDone ?: 0) > 0 }
            assertTrue(File(staging, id).exists())
            val took = measureTime { jobs.cancel(id) }
            assertTrue("$kind took $took", took < 2.seconds)
            assertFalse(File(staging, id).exists())
            assertEquals(JobState.Cancelled, waitFor(id, 5.seconds) { true }.job.state)
            delay(1.seconds)
            assertFalse("$kind was still writing", File(staging, id).exists())
        }
    }

    @Test
    fun anotherAppCannotStartTestJobs() {
        val info = application.packageManager.getActivityInfo(
            ComponentName(application, "com.ta7weel.app.TestJobsActivity"),
            0
        )
        assertEquals("android.permission.DUMP", info.permission)
    }
}
