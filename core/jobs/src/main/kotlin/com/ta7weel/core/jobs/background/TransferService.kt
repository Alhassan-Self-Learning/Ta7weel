package com.ta7weel.core.jobs.background

import android.app.job.JobParameters
import android.app.job.JobService
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import com.ta7weel.core.jobs.HostStop
import com.ta7weel.core.jobs.jobSystem
import com.ta7weel.core.jobs.notice.JobNotices
import com.ta7weel.core.model.JobKind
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
        // True asks for the same job again. It ends at once if everything was cancelled in the meantime.
        return !byUser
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
            val waitsAgain = next?.network != null && next.network.name == params.extras.getString(NEED)
            val rest = if (waitsAgain) next.copy(network = null).takeIf { it.at != null } else next
            if (rest != null || !waitsAgain) jobs.planNext(JobKind.Download, rest)
            jobFinished(params, waitsAgain)
        }
    }

    companion object {
        const val NEED = "network"

        /** Different for every time a run was asked for. */
        const val RUN = "run"
        private const val TAG = "Ta7weelJobs"
        private val NOTICE = JobNotices.progressId(JobKind.Download)
        private val JobParameters.run: String? get() = extras.getString(RUN)
    }
}
