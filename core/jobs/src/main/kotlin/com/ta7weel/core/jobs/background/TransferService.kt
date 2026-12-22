package com.ta7weel.core.jobs.background

import android.app.job.JobParameters
import android.app.job.JobService
import android.os.Build
import androidx.annotation.RequiresApi
import com.ta7weel.core.jobs.HostStop
import com.ta7weel.core.jobs.jobSystem
import com.ta7weel.core.jobs.notice.JobNotices
import com.ta7weel.core.model.JobKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Runs the downloads as one user-initiated transfer job, so there is one notification for all of them. */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
internal class TransferService : JobService() {
    private val scope = CoroutineScope(Dispatchers.Main.immediate)
    private var work: Job? = null

    @Volatile
    private var stopReason = HostStop.System

    override fun onStartJob(params: JobParameters): Boolean {
        val jobs = jobSystem
        val id = JobNotices.progressId(JobKind.Download)
        setNotification(params, id, jobs.firstNotice(JobKind.Download), JOB_END_NOTIFICATION_POLICY_REMOVE)
        stopReason = HostStop.System
        work = scope.launch {
            val updates = launch {
                jobs.progressNotices(JobKind.Download).collect {
                    setNotification(params, id, it, JOB_END_NOTIFICATION_POLICY_REMOVE)
                }
            }
            val next = jobs.host(JobKind.Download) { stopReason }
            updates.cancel()
            // The same job can wait for the same network again. For anything else a new one is needed.
            val waitsAgain = next?.network != null && next.network.name == params.extras.getString(NEED)
            val rest = if (waitsAgain) next.copy(network = null).takeIf { it.at != null } else next
            if (rest != null || !waitsAgain) jobs.planNext(JobKind.Download, rest)
            jobFinished(params, waitsAgain)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        val byUser = params.stopReason == JobParameters.STOP_REASON_USER
        stopReason = if (byUser) HostStop.User else HostStop.System
        work?.cancel()
        // True asks for the same job again. It ends at once if everything was cancelled in the meantime.
        return !byUser
    }

    companion object {
        const val NEED = "network"
    }
}
