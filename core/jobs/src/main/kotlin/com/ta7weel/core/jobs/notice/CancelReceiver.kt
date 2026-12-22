package com.ta7weel.core.jobs.notice

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.ta7weel.core.jobs.jobSystem
import com.ta7weel.core.model.JobKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** The Cancel button of a progress notification. */
internal class CancelReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val kind = JobKind.valueOf(intent.getStringExtra(KIND) ?: return)
        val id = intent.getStringExtra(JOB)
        val jobs = context.jobSystem
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                if (id == null) jobs.cancelAll(kind) else jobs.cancel(id)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val KIND = "kind"
        private const val JOB = "job"

        fun intent(context: Context, kind: JobKind, jobId: String?): Intent =
            Intent(context, CancelReceiver::class.java).putExtra(KIND, kind.name).putExtra(JOB, jobId)
    }
}
