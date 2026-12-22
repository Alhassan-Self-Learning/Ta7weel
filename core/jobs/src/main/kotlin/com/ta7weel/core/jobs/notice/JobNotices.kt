package com.ta7weel.core.jobs.notice

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import com.ta7weel.core.database.BatchEntity
import com.ta7weel.core.database.JobEntity
import com.ta7weel.core.jobs.JobEnvironment
import com.ta7weel.core.jobs.JobSnapshot
import com.ta7weel.core.jobs.R
import com.ta7weel.core.jobs.isActive
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.JobKind
import com.ta7weel.core.model.JobState

/** Builds and posts every notification. When the user has not allowed them, posting does nothing. */
internal class JobNotices(private val context: Context, private val environment: JobEnvironment) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    /** One notice for a whole queue. [jobs] are its unfinished ones, the running ones first. */
    fun progress(kind: JobKind, jobs: List<JobSnapshot>): Notification {
        val texts = environment.localizedContext()
        val first = jobs.firstOrNull()
        val percent = first?.progress?.percent?.takeIf { first.job.state == JobState.Running }
        return builder(texts, PROGRESS_CHANNEL)
            .setContentTitle(first?.job?.inputName ?: texts.getString(R.string.jobs_notice_starting))
            .setContentText(first?.let { status(texts, it.job, percent) })
            .setSubText(more(texts, jobs.size - 1))
            .setProgress(100, percent ?: 0, percent == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                }
                if (jobs.isNotEmpty()) addAction(cancelAction(texts, kind, jobs))
            }
            .build()
    }

    private fun status(texts: Context, job: JobEntity, percent: Int?): String = when {
        percent != null -> environment.formatPercent(percent)
        job.state == JobState.Verifying -> texts.getString(R.string.jobs_notice_saving)
        job.state.isActive || job.state == JobState.Queued -> texts.getString(R.string.jobs_notice_working)
        job.errorCode == ErrorCode.TooHot -> texts.getString(R.string.jobs_notice_too_hot)
        job.errorCode == ErrorCode.WaitingForWifi -> texts.getString(R.string.jobs_notice_wifi)
        job.errorCode == ErrorCode.NoConnection -> texts.getString(R.string.jobs_notice_connection)
        else -> texts.getString(R.string.jobs_notice_retry)
    }

    private fun more(texts: Context, count: Int): String? = if (count < 1) {
        null
    } else {
        texts.resources.getQuantityString(R.plurals.jobs_notice_more, count, environment.formatCount(count))
    }

    private fun cancelAction(texts: Context, kind: JobKind, jobs: List<JobSnapshot>): Notification.Action {
        val single = jobs.singleOrNull()?.job?.id
        val label = if (single == null) R.string.jobs_notice_cancel_all else R.string.jobs_notice_cancel
        val intent = PendingIntent.getBroadcast(
            context,
            kind.ordinal,
            CancelReceiver.intent(context, kind, single),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val icon = Icon.createWithResource(context, R.drawable.ic_jobs_notice)
        return Notification.Action.Builder(icon, texts.getString(label), intent).build()
    }

    /** Says how a batch ended. What the user cancelled needs no notice. */
    fun showResult(batch: BatchEntity, jobs: List<JobEntity>) {
        val done = jobs.count { it.state == JobState.Done }
        val failed = jobs.count { it.state == JobState.Failed }
        val paused = jobs.count { it.state == JobState.Paused }
        if (done + failed + paused == 0) {
            manager.cancel(batch.id, RESULT)
            return
        }
        val texts = environment.localizedContext()
        fun counted(plural: Int, count: Int) = if (count == 0) {
            null
        } else {
            texts.resources.getQuantityString(plural, count, environment.formatCount(count))
        }
        val parts = listOfNotNull(
            counted(R.plurals.jobs_notice_done, done),
            counted(R.plurals.jobs_notice_failed, failed),
            counted(R.plurals.jobs_notice_paused, paused)
        )
        val notice = builder(texts, RESULT_CHANNEL)
            .setContentTitle(batch.title)
            .setContentText(parts.reduce { all, part -> texts.getString(R.string.jobs_notice_join, all, part) })
            .setAutoCancel(true)
            .setGroup(RESULT_CHANNEL)
            .build()
        manager.notify(batch.id, RESULT, notice)
    }

    fun showTimeLimit() {
        val texts = environment.localizedContext()
        val body = texts.getString(R.string.jobs_notice_limit_body)
        val notice = builder(texts, RESULT_CHANNEL)
            .setContentTitle(texts.getString(R.string.jobs_notice_limit_title))
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .build()
        manager.notify(TIME_LIMIT, notice)
    }

    fun hideTimeLimit() = manager.cancel(TIME_LIMIT)

    /** Creating a channel again only renames it, for when the language has changed. */
    private fun builder(texts: Context, channel: String): Notification.Builder {
        val (name, importance) = if (channel == PROGRESS_CHANNEL) {
            R.string.jobs_channel_progress to NotificationManager.IMPORTANCE_LOW
        } else {
            R.string.jobs_channel_results to NotificationManager.IMPORTANCE_DEFAULT
        }
        manager.createNotificationChannel(NotificationChannel(channel, texts.getString(name), importance))
        val open = PendingIntent.getActivity(
            context,
            0,
            environment.openActivity(),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_jobs_notice)
            .setContentIntent(open)
    }

    companion object {
        const val PROGRESS_CHANNEL = "progress"
        const val RESULT_CHANNEL = "results"
        private const val RESULT = 3
        private const val TIME_LIMIT = 4

        fun progressId(kind: JobKind): Int = when (kind) {
            JobKind.Conversion -> 1
            JobKind.Download -> 2
        }
    }
}
