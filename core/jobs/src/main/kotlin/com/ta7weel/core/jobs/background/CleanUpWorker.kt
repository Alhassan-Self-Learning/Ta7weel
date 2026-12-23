package com.ta7weel.core.jobs.background

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.ta7weel.core.files.StagingArea
import com.ta7weel.core.jobs.jobSystem

/** Deletes what forgotten jobs left behind, and links that have been kept for long enough. */
internal class CleanUpWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        StagingArea(applicationContext).deleteOlderThan()
        applicationContext.jobSystem.forget()
        return Result.success()
    }
}
