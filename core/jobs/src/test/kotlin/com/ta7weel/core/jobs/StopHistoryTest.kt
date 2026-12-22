package com.ta7weel.core.jobs

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowActivityManager.ApplicationExitInfoBuilder

@RunWith(AndroidJUnit4::class)
class StopHistoryTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val now = 10_000_000L

    private fun history(sinceBoot: Long = 5_000_000) = StopHistory(context, { now }, { sinceBoot })

    private fun ended(reason: Int, at: Long = now - 100) =
        shadowOf(context.getSystemService(ActivityManager::class.java)).addApplicationExitInfo(
            ApplicationExitInfoBuilder.newBuilder()
                .setProcessName(context.packageName)
                .setReason(reason)
                .setTimestamp(at)
                .build()
        )

    @Test
    fun aKillByThePhoneIsRememberedUntilTheHelpWasSeen() {
        ended(ApplicationExitInfo.REASON_SIGNALED)
        history().record(lastSeen = now - 500)
        val later = history()
        assertTrue(later.needsExplaining.value)
        later.explained()
        assertFalse(later.needsExplaining.value)
        assertFalse(history().needsExplaining.value)
        assertTrue("The stronger setting stays on offer", history().hasStoppedBefore)
    }

    @Test
    fun aRestartOfThePhoneIsNotItsFault() {
        history(sinceBoot = 100).record(lastSeen = now - 500)
        assertFalse(history().hasStoppedBefore)
    }

    @Test
    fun faultsAndUpdatesOfTheAppAreNotThePhonesFault() {
        val own = listOf(
            ApplicationExitInfo.REASON_CRASH,
            ApplicationExitInfo.REASON_CRASH_NATIVE,
            ApplicationExitInfo.REASON_ANR,
            ApplicationExitInfo.REASON_PACKAGE_UPDATED
        )
        val blamed = own.filter { reason ->
            ended(reason)
            history().record(lastSeen = now - 500)
            history().hasStoppedBefore
        }
        assertEquals(emptyList<Int>(), blamed)
    }

    @Test
    fun anOlderExitSaysNothingAboutThisJob() {
        ended(ApplicationExitInfo.REASON_CRASH, at = now - 1_000)
        history().record(lastSeen = now - 500)
        assertTrue(history().hasStoppedBefore)
    }
}
