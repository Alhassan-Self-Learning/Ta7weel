package com.ta7weel.core.jobs.background

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.ta7weel.core.files.StagingArea

/** Deletes what forgotten jobs left behind. */
internal class CleanUpWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        StagingArea(applicationContext).deleteOlderThan()
        return Result.success()
    }
}
