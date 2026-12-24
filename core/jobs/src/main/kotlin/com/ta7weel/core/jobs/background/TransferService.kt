package com.ta7weel.core.jobs.background

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.PersistableBundle
import android.util.Log
import androidx.annotation.RequiresApi
import com.ta7weel.core.jobs.HostStop
import com.ta7weel.core.jobs.NetworkNeed
import com.ta7weel.core.jobs.jobSystem
import com.ta7weel.core.jobs.notice.JobNotices
import com.ta7weel.core.model.JobKind
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * Runs the downloads as one user-initiated transfer job, so there is one notification for all of them.
 *
 * Asking for the job while it runs replaces it. Android can start the new run before it stops the old one, and
 * both arrive at this one service, so every run is kept apart by its [RUN].
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
internal class TransferService : JobService() {
    private val scope = CoroutineScope(Dispatchers.Main.immediate)

    /** Used on the main thread only. */
    private val runs = mutableMapOf<String?, Run>()

    override fun onStartJob(params: JobParameters): Boolean {
        setNotification(params, NOTICE, jobSystem.firstNotice(JobKind.Download), JOB_END_NOTIFICATION_POLICY_REMOVE)
        val run = Run(params)
        runs.put(params.run, run)?.stop(HostStop.System)
        run.start()
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        val byUser = params.stopReason == JobParameters.STOP_REASON_USER
        Log.i(TAG, "Android stopped a transfer. Reason: ${params.stopReason}")
        runs.remove(params.run)?.stop(if (byUser) HostStop.User else HostStop.System)
        // Android lets the same job wait before it starts again, even when another network is there already. A new one
        // starts at once, but Android only takes it while the app is visible.
        val asksAnew = params.stopReason == JobParameters.STOP_REASON_CONSTRAINT_CONNECTIVITY &&
            startTransfer(this, params.need)
        // True asks for the same job again. It ends at once if everything was cancelled in the meantime.
        return !byUser && !asksAnew
    }

    private inner class Run(private val params: JobParameters) {
        private var work: Job? = null

        @Volatile
        private var stopReason = HostStop.System

        fun start() {
            work = scope.launch { host() }
        }

        fun stop(reason: HostStop) {
            stopReason = reason
            work?.cancel()
        }

        private suspend fun host() = coroutineScope {
            val jobs = jobSystem
            val updates = launch {
                jobs.progressNotices(JobKind.Download).collect {
                    setNotification(params, NOTICE, it, JOB_END_NOTIFICATION_POLICY_REMOVE)
                }
            }
            val next = jobs.host(JobKind.Download) { stopReason }
            updates.cancel()
            runs.remove(params.run, this@Run)
            // The same job can wait for the same network again. For anything else a new one is needed.
            val waitsAgain = next?.network != null && next.network == params.need
            val rest = if (waitsAgain) next.copy(network = null).takeIf { it.at != null } else next
            if (rest != null || !waitsAgain) jobs.planNext(JobKind.Download, rest)
            jobFinished(params, waitsAgain)
        }
    }

    companion object {
        const val NEED = "network"

        /** Different for every time a run was asked for. */
        const val RUN = "run"
        private val NOTICE = JobNotices.progressId(JobKind.Download)
        private val JobParameters.run: String? get() = extras.getString(RUN)
        private val JobParameters.need: NetworkNeed
            get() = NetworkNeed.entries.firstOrNull { it.name == extras.getString(NEED) } ?: NetworkNeed.Any
    }
}

private const val TAG = "Ta7weelJobs"
internal const val TRANSFER_JOB = 7001

/** The shortest that Android allows. */
private const val WAIT_BEFORE_NEXT_TRY = 10_000L

/** False when Android does not allow it now, because the app is in the background. */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
internal fun startTransfer(context: Context, need: NetworkNeed): Boolean {
    val network = NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    if (need == NetworkNeed.Unmetered) network.addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    val job = JobInfo.Builder(TRANSFER_JOB, ComponentName(context, TransferService::class.java))
        .setUserInitiated(true)
        .setRequiredNetwork(network.build())
        .setPersisted(true)
        // Otherwise it is 30 seconds after the first lost connection, and twice as long after each further one.
        .setBackoffCriteria(WAIT_BEFORE_NEXT_TRY, JobInfo.BACKOFF_POLICY_LINEAR)
        .setExtras(
            PersistableBundle().apply {
                putString(TransferService.NEED, need.name)
                putString(TransferService.RUN, UUID.randomUUID().toString())
            }
        )
        .build()
    return try {
        context.getSystemService(JobScheduler::class.java).schedule(job) == JobScheduler.RESULT_SUCCESS
    } catch (e: RuntimeException) {
        // Some phone makers changed the rules for who may do this, and answer with exceptions.
        Log.w(TAG, "A transfer job was refused: ${e.javaClass.name}")
        false
    }
}
