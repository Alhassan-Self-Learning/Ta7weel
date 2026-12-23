package com.ta7weel.core.jobs.background

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.PersistableBundle
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.ta7weel.core.jobs.NetworkNeed
import com.ta7weel.core.jobs.NextRun
import com.ta7weel.core.model.JobKind
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Picks the best that this version of Android offers.
 *
 * | Work | First choice |
 * | --- | --- |
 * | Downloads, Android 14 and later | A user-initiated transfer job. It has no daily limit |
 * | Conversions, Android 16 and later | A foreground service of our own. See docs/decisions/0009 |
 * | Everything else | WorkManager, as a foreground service where Android allows it |
 *
 * The first two can only start while the app is visible. WorkManager takes over when it is not.
 */
internal class AndroidHosts(private val context: Context) : Hosts {
    private val workManager get() = WorkManager.getInstance(context)
    private val jobScheduler get() = context.getSystemService(JobScheduler::class.java)

    override fun schedule(kind: JobKind, next: NextRun) {
        next.at?.let { wakeAt(kind, it) }
        if (next.network == null && next.at != null) return
        val started = when {
            kind == JobKind.Download && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE ->
                startTransfer(next.network ?: NetworkNeed.Any)

            kind == JobKind.Conversion && hasConversionService -> startConversionService(context)

            else -> false
        }
        if (!started) startWork(kind, next.network)
        if (kind == JobKind.Conversion && hasConversionService) checkRegularly()
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun startTransfer(need: NetworkNeed): Boolean {
        val network = NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        if (need == NetworkNeed.Unmetered) network.addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        val job = JobInfo.Builder(TRANSFER_JOB, ComponentName(context, TransferService::class.java))
            .setUserInitiated(true)
            .setRequiredNetwork(network.build())
            .setPersisted(true)
            .setExtras(
                PersistableBundle().apply {
                    putString(TransferService.NEED, need.name)
                    putString(TransferService.RUN, UUID.randomUUID().toString())
                }
            )
            .build()
        return try {
            jobScheduler.schedule(job) == JobScheduler.RESULT_SUCCESS
        } catch (e: RuntimeException) {
            // Some phone makers changed the rules for who may do this, and answer with exceptions.
            Log.w(TAG, "A transfer job was refused: ${e.javaClass.name}")
            false
        }
    }

    private fun startWork(kind: JobKind, need: NetworkNeed?) {
        val request = OneTimeWorkRequestBuilder<QueueWorker>()
            .setInputData(workDataOf(QueueWorker.KIND to kind.name))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(networkType(need)).build())
            .build()
        // This is only called while no host is working, so nothing that runs is replaced.
        workManager.enqueueUniqueWork(name(RUN, kind), ExistingWorkPolicy.REPLACE, request)
    }

    private fun networkType(need: NetworkNeed?) = when (need) {
        null -> NetworkType.NOT_REQUIRED
        NetworkNeed.Any -> NetworkType.CONNECTED
        NetworkNeed.Unmetered -> NetworkType.UNMETERED
    }

    private fun wakeAt(kind: JobKind, time: Long) {
        val request = OneTimeWorkRequestBuilder<QueueWorker>()
            .setInputData(workDataOf(QueueWorker.KIND to kind.name))
            .setInitialDelay((time - System.currentTimeMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS)
            .build()
        workManager.enqueueUniqueWork(name(WAKE, kind), ExistingWorkPolicy.REPLACE, request)
    }

    /** WorkManager and transfer jobs come back after the process was killed. A service of our own might not. */
    private fun checkRegularly() {
        val request = PeriodicWorkRequestBuilder<QueueWorker>(CHECK_MINUTES, TimeUnit.MINUTES)
            .setInputData(workDataOf(QueueWorker.KIND to JobKind.Conversion.name))
            .setInitialDelay(CHECK_MINUTES, TimeUnit.MINUTES)
            .build()
        workManager.enqueueUniquePeriodicWork(
            name(CHECK, JobKind.Conversion),
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    override fun allDone(kind: JobKind) {
        // Not RUN: the caller can be that very worker, and it would end as cancelled.
        workManager.cancelUniqueWork(name(WAKE, kind))
        workManager.cancelUniqueWork(name(CHECK, kind))
    }

    override fun standDown(kind: JobKind) {
        allDone(kind)
        workManager.cancelUniqueWork(name(RUN, kind))
    }

    override fun cleanUpRegularly() {
        workManager.enqueueUniquePeriodicWork(
            "clean-up",
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<CleanUpWorker>(1, TimeUnit.DAYS).build()
        )
    }

    private companion object {
        const val TRANSFER_JOB = 7001
        const val RUN = "run"
        const val WAKE = "wake"
        const val CHECK = "check"
        const val CHECK_MINUTES = 15L
        const val TAG = "Ta7weelJobs"

        fun name(purpose: String, kind: JobKind) = "$purpose-${kind.name}"
    }
}
