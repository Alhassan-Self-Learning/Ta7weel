package com.ta7weel.core.jobs.background

import com.ta7weel.core.jobs.NextRun
import com.ta7weel.core.model.JobKind

/** Gets the app time in the background. The rest of the job system does not know how. */
internal interface Hosts {
    /** Makes sure that something runs the jobs of [kind] at the time [next] names. */
    fun schedule(kind: JobKind, next: NextRun)

    /** Nothing is left to do. Forget what was scheduled for later. */
    fun allDone(kind: JobKind)

    /** There is work, but no time for it until the app is opened. Forget everything that was scheduled. */
    fun standDown(kind: JobKind)

    /** Deletes old unfinished files once a day. */
    fun cleanUpRegularly()
}
