package com.ta7weel.core.jobs

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.SystemClock
import androidx.annotation.RequiresApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Remembers whether the phone ended the app while a job was running, so that the app can explain it.
 *
 * Kept in a file of its own, which is never backed up, because it is about this phone.
 */
internal class StopHistory(
    private val context: Context,
    private val now: () -> Long = System::currentTimeMillis,
    private val sinceBoot: () -> Long = SystemClock::elapsedRealtime
) {
    private val preferences = context.getSharedPreferences("jobs", Context.MODE_PRIVATE)
    private val unexplained = MutableStateFlow(preferences.getBoolean(UNEXPLAINED, false))

    /** True from the moment the phone stopped a job until the user has seen what helps. */
    val needsExplaining: StateFlow<Boolean> = unexplained

    /** True when the phone has stopped a job before. Only then is a stronger setting worth suggesting. */
    val hasStoppedBefore: Boolean get() = preferences.getBoolean(STOPPED, false)

    /** Call when a job is found that was running at [lastSeen] and is not any more. */
    fun record(lastSeen: Long) {
        if (wasStoppedByPhone(lastSeen)) recordNow()
    }

    /** Call when the app itself is told that the phone stops it. */
    fun recordNow() {
        preferences.edit().putBoolean(STOPPED, true).putBoolean(UNEXPLAINED, true).apply()
        unexplained.value = true
    }

    fun explained() {
        preferences.edit().putBoolean(UNEXPLAINED, false).apply()
        unexplained.value = false
    }

    /** A restart of the phone, an update or a fault in Ta7weel itself is not the battery manager's doing. */
    private fun wasStoppedByPhone(lastSeen: Long): Boolean {
        val bootedAt = now() - sinceBoot()
        if (bootedAt > lastSeen) return false
        // Before Android 11 nobody can tell. The advice does no harm then.
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.R || exitWasNotOurs(lastSeen)
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun exitWasNotOurs(lastSeen: Long): Boolean {
        val exits = context.getSystemService(ActivityManager::class.java)
            .getHistoricalProcessExitReasons(null, 0, 10)
        val exit = exits.firstOrNull { it.processName == context.packageName && it.timestamp >= lastSeen }
        return exit == null || exit.reason !in ownReasons
    }

    private companion object {
        const val STOPPED = "stopped_by_phone"
        const val UNEXPLAINED = "stop_not_explained"

        // Plain numbers. Versions of Android that do not know a reason never give it.
        @SuppressLint("InlinedApi")
        @RequiresApi(Build.VERSION_CODES.R)
        val ownReasons = setOf(
            ApplicationExitInfo.REASON_CRASH,
            ApplicationExitInfo.REASON_CRASH_NATIVE,
            ApplicationExitInfo.REASON_ANR,
            ApplicationExitInfo.REASON_INITIALIZATION_FAILURE,
            ApplicationExitInfo.REASON_EXIT_SELF,
            ApplicationExitInfo.REASON_PERMISSION_CHANGE,
            ApplicationExitInfo.REASON_PACKAGE_UPDATED,
            ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE
        )
    }
}
