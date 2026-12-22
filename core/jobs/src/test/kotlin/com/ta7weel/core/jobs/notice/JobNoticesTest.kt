package com.ta7weel.core.jobs.notice

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.database.BatchEntity
import com.ta7weel.core.database.JobEntity
import com.ta7weel.core.database.JobProgressEntity
import com.ta7weel.core.jobs.CountingOptions
import com.ta7weel.core.jobs.JobEnvironment
import com.ta7weel.core.jobs.JobSettings
import com.ta7weel.core.jobs.JobSnapshot
import com.ta7weel.core.jobs.TestPhone
import com.ta7weel.core.jobs.countingJob
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.JobKind
import com.ta7weel.core.model.JobState
import java.util.Locale
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class JobNoticesTest {
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private var language = "en"
    private val notices = JobNotices(
        context,
        object : JobEnvironment {
            override val settings = flowOf(JobSettings())

            override fun localizedContext(): Context = context.createConfigurationContext(
                Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag(language)) }
            )

            override fun formatCount(value: Int) = "<$value>"

            override fun formatPercent(value: Int) = "<$value>%"

            override fun openActivity() = Intent(Intent.ACTION_MAIN).setPackage(context.packageName)
        }
    )
    private val batch = BatchEntity("batch", "3 files", 0)

    private fun job(id: String, state: JobState, error: ErrorCode? = null) = JobEntity(
        id = id,
        batchId = batch.id,
        kind = JobKind.Conversion,
        state = state,
        errorCode = error,
        inputName = "$id.mkv",
        options = "{}",
        createdAt = 0
    )

    private val Notification.title get() = extras.getCharSequence(Notification.EXTRA_TITLE).toString()
    private val Notification.text get() = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
    private val Notification.more get() = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()

    @Test
    fun oneNoticeStandsForTheWholeQueue() {
        val running = JobSnapshot(job("a", JobState.Running), JobProgressEntity("a", 40, 100, 40, null, 0), listOf())
        val queued = JobSnapshot(job("b", JobState.Queued), null, listOf())
        val notice = notices.progress(JobKind.Conversion, listOf(running, queued, queued))
        assertEquals(listOf("a.mkv", "<40>%", "<2> more"), listOf(notice.title, notice.text, notice.more))
        assertEquals(40, notice.extras.getInt(Notification.EXTRA_PROGRESS))
        assertEquals("Cancel all", notice.actions.single().title)
        val alone = notices.progress(JobKind.Conversion, listOf(running))
        assertNull(alone.more)
        assertEquals("Cancel", alone.actions.single().title)
    }

    @Test
    fun aWaitingQueueSaysWhy() {
        fun text(error: ErrorCode) = notices.progress(
            JobKind.Conversion,
            listOf(JobSnapshot(job("a", JobState.Waiting, error), null, listOf()))
        ).text
        assertEquals("Waiting for the phone to cool down", text(ErrorCode.TooHot))
        assertEquals("Waiting for Wi-Fi", text(ErrorCode.WaitingForWifi))
        assertEquals("Waiting for a connection", text(ErrorCode.NoConnection))
        assertEquals("Trying again soon", text(ErrorCode.Unknown))
    }

    @Test
    fun aBatchEndsWithOneResult() {
        val jobs = listOf(
            job("a", JobState.Done),
            job("b", JobState.Done),
            job("c", JobState.Failed, ErrorCode.DamagedFile),
            job("d", JobState.Cancelled)
        )
        notices.showResult(batch, jobs)
        val posted = manager.activeNotifications.single().notification
        assertEquals("3 files" to "<2> finished, <1> failed", posted.title to posted.text)
        language = "ar"
        notices.showResult(batch, jobs)
        assertEquals("اكتملت عمليتان، فشلت عملية واحدة", manager.activeNotifications.single().notification.text)
    }

    @Test
    fun cancellingEverythingNeedsNoNotice() {
        notices.showResult(batch, listOf(job("a", JobState.Cancelled)))
        assertEquals(0, manager.activeNotifications.size)
    }

    @Test
    fun jobsRunWhenNotificationsAreOff() {
        shadowOf(manager).setNotificationsEnabled(false)
        val phone = TestPhone().apply { startApp() }
        try {
            val (id) = phone.submit(countingJob(JobKind.Conversion, "a.mkv", CountingOptions(2)))
            phone.waitFor(id, JobState.Done)
        } finally {
            phone.close()
        }
    }

    @Test
    fun aRealBatchPostsItsResultOnlyAtTheEnd() {
        val phone = TestPhone().apply { startApp() }
        try {
            val quick = countingJob(JobKind.Conversion, "a.mkv", CountingOptions(1))
            val slow = countingJob(JobKind.Conversion, "b.mkv", CountingOptions(20))
            val (first, second) = phone.submit(quick, slow, title = "Two files")
            phone.waitFor(first, JobState.Done)
            phone.waitForPercent(second, 5, 20)
            assertFalse(manager.activeNotifications.any { it.tag != null })
            phone.waitFor(second, JobState.Done)
            runBlocking { phone.within(5.seconds) { manager.activeNotifications.any { it.tag != null } } }
            val result = manager.activeNotifications.single { it.tag != null }.notification
            assertEquals("Two files", result.title)
            assertTrue(result.text.orEmpty().startsWith("2 "))
        } finally {
            phone.close()
        }
    }
}
