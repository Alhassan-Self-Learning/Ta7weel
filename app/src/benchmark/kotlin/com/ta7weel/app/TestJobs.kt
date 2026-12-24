package com.ta7weel.app

import android.content.Context
import android.content.Intent
import com.ta7weel.core.jobs.JobWork

/** The speed test takes the place of the made-up jobs. */
internal fun testJobsOpener(context: Context): (() -> Unit)? =
    { context.startActivity(Intent(context, SpeedTestActivity::class.java)) }

internal fun testWorks(): Set<JobWork> = emptySet()
