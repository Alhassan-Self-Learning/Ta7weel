package com.ta7weel.app

import android.content.Context
import com.ta7weel.core.jobs.JobWork

/** Release builds have no made-up jobs. */
@Suppress("UnusedParameter")
internal fun testJobsOpener(context: Context): (() -> Unit)? = null

@Suppress("UnusedParameter")
internal fun testWorks(context: Context): Set<JobWork> = emptySet()
