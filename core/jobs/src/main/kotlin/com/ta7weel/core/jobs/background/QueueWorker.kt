package com.ta7weel.core.jobs.background

import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkInfo
import androidx.work.WorkerParameters
import com.ta7weel.core.jobs.HostStop
import com.ta7weel.core.jobs.jobSystem
import com.ta7weel.core.jobs.notice.JobNotices
import com.ta7weel.core.model.JobKind
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * Runs a queue in WorkManager.
 *
 * As a foreground service it can go on for hours. Android refuses that when the app is in the background, for
 * example after a restart. Then the work still runs, in pieces of up to ten minutes.
 */
internal class QueueWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    private val kind = JobKind.valueOf(checkNotNull(inputData.getString(KIND)))

    override suspend fun doWork(): Result {
        val jobs = applicationContext.jobSystem
        if (jobs.isRunning(kind)) return Result.success()
        if (kind == JobKind.Conversion && hasConversionService && startConversionService(applicationContext)) {
            return Result.success()
        }
        val inForeground = goToForeground()
        val next = coroutineScope {
            val updates = launch {
                val notifications = applicationContext.getSystemService(NotificationManager::class.java)
                if (inForeground) {
                    jobs.progressNotices(kind).collect { notifications.notify(JobNotices.progressId(kind), it) }
                }
            }
            try {
                jobs.host(kind) { reason() }
            } finally {
                if (isStoppedFromOutside) jobs.onStoppedFromOutside(kind)
                updates.cancel()
            }
        }
        jobs.planNext(kind, next)
        return Result.success()
    }

    private suspend fun goToForeground(): Boolean = try {
        setForeground(foregroundInfo)
        true
    } catch (_: IllegalStateException) {
        false
    }

    /** Android 10 and 11 ask for this when work has to start at once. */
    override suspend fun getForegroundInfo() = foregroundInfo

    private val foregroundInfo: ForegroundInfo
        get() = ForegroundInfo(
            JobNotices.progressId(kind),
            applicationContext.jobSystem.firstNotice(kind),
            if (kind == JobKind.Conversion && Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            }
        )

    private val isStoppedFromOutside: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && stopReason == WorkInfo.STOP_REASON_USER

    private fun reason(): HostStop = when {
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S -> HostStop.System
        stopReason == WorkInfo.STOP_REASON_FOREGROUND_SERVICE_TIMEOUT -> HostStop.TimeLimit
        else -> HostStop.System
    }

    companion object {
        const val KIND = "kind"
    }
}
