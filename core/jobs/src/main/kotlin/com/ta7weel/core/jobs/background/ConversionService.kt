package com.ta7weel.core.jobs.background

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import com.ta7weel.core.jobs.HostStop
import com.ta7weel.core.jobs.jobSystem
import com.ta7weel.core.jobs.notice.JobNotices
import com.ta7weel.core.model.JobKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Runs the conversions from Android 16 on.
 *
 * There, WorkManager's own foreground service counts against a quota of about 20 minutes an hour, even while it
 * is visible to the user. A service that the app starts by itself has six hours a day.
 */
@RequiresApi(Build.VERSION_CODES.BAKLAVA)
internal class ConversionService : Service() {
    private val scope = CoroutineScope(Dispatchers.Main.immediate)
    private var work: Job? = null
    private var lastStart = 0

    @Volatile
    private var stopReason = HostStop.System

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        try {
            startForeground(
                JobNotices.progressId(JobKind.Conversion),
                jobSystem.firstNotice(JobKind.Conversion),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
            )
        } catch (_: IllegalStateException) {
            // Android started it again by itself, at a time when that is not allowed. The regular check goes on.
            if (work == null) stopSelf()
            return START_NOT_STICKY
        }
        if (work == null) work = scope.launch { run() }
        return START_STICKY
    }

    private suspend fun run() {
        val jobs = jobSystem
        val notifications = getSystemService(NotificationManager::class.java)
        val updates = scope.launch {
            jobs.progressNotices(JobKind.Conversion).collect {
                notifications.notify(JobNotices.progressId(JobKind.Conversion), it)
            }
        }
        // Without this the processor sleeps when the screen goes off. Jobs and workers get one from Android.
        val awake = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Ta7weel:conversions")
        awake.acquire(LONGEST_RUN_MILLIS)
        try {
            do {
                val current = lastStart
                val next = jobs.host(JobKind.Conversion) { stopReason }
                jobs.planNext(JobKind.Conversion, next)
                // A start that came in the last moment was for a job that this run did not see.
            } while (lastStart != current)
        } finally {
            updates.cancel()
            if (awake.isHeld) awake.release()
            work = null
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(lastStart)
        }
    }

    /** The six hours are used up. Android ends the app if the service is still there a few seconds later. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        stopReason = HostStop.TimeLimit
        work?.cancel() ?: stopSelf()
    }

    override fun onDestroy() {
        work?.cancel()
    }

    private companion object {
        const val LONGEST_RUN_MILLIS = 6 * 60 * 60 * 1000L
    }
}

@get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.BAKLAVA)
internal val hasConversionService: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA

/** False when Android does not allow it now, because the app is in the background. */
@RequiresApi(Build.VERSION_CODES.BAKLAVA)
internal fun startConversionService(context: Context): Boolean = try {
    context.startForegroundService(Intent(context, ConversionService::class.java))
    true
} catch (_: IllegalStateException) {
    false
}
