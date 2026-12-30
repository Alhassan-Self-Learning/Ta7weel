package com.ta7weel.core.jobs

import com.ta7weel.core.model.JobState
import com.ta7weel.core.model.JobState.Cancelled
import com.ta7weel.core.model.JobState.Done
import com.ta7weel.core.model.JobState.Failed
import com.ta7weel.core.model.JobState.Paused
import com.ta7weel.core.model.JobState.Queued
import com.ta7weel.core.model.JobState.Running
import com.ta7weel.core.model.JobState.Verifying
import com.ta7weel.core.model.JobState.Waiting

/** Everything that can happen to a job. */
enum class JobEvent {
    /** Its turn has come. */
    Start,

    /** It cannot run now, and continues by itself: no connection, a hot phone, or a delay before the next try. */
    Block,

    /** What it waited for is there. */
    Unblock,

    /** It stops until someone says otherwise. */
    Pause,
    Resume,

    /** The work is complete. The result is checked and saved. */
    Verify,
    Finish,
    Fail,
    Cancel,

    /** Starts again from the beginning. */
    Retry,

    /** The app or its background time ended in the middle of the work. */
    Interrupt
}

/** The states a job never leaves by itself. */
val JobState.hasEnded: Boolean get() = this == Done || this == Failed || this == Cancelled

/** The states in which a worker holds the job. */
internal val JobState.isActive: Boolean get() = this == Running || this == Verifying

private val transitions: Map<JobState, Map<JobEvent, JobState>> = mapOf(
    Queued to mapOf(
        JobEvent.Start to Running,
        JobEvent.Block to Waiting,
        JobEvent.Pause to Paused,
        JobEvent.Cancel to Cancelled
    ),
    // Blocking it again changes only the reason. Resuming it is the user who does not want to wait.
    Waiting to mapOf(
        JobEvent.Block to Waiting,
        JobEvent.Unblock to Queued,
        JobEvent.Resume to Queued,
        JobEvent.Pause to Paused,
        JobEvent.Cancel to Cancelled
    ),
    Running to mapOf(
        JobEvent.Block to Waiting,
        JobEvent.Pause to Paused,
        JobEvent.Verify to Verifying,
        JobEvent.Fail to Failed,
        JobEvent.Cancel to Cancelled,
        JobEvent.Interrupt to Queued
    ),
    // Nothing blocks it any more: the result is on the phone, and saving it is short.
    Verifying to mapOf(
        JobEvent.Pause to Paused,
        JobEvent.Finish to Done,
        JobEvent.Fail to Failed,
        JobEvent.Cancel to Cancelled,
        JobEvent.Interrupt to Queued
    ),
    Paused to mapOf(
        JobEvent.Resume to Queued,
        JobEvent.Cancel to Cancelled
    ),
    Failed to mapOf(JobEvent.Retry to Queued),
    Cancelled to mapOf(JobEvent.Retry to Queued),
    Done to emptyMap()
)

/**
 * The only place that decides how a job may change. Null means that the change is not allowed, and the job
 * stays as it is.
 */
fun transition(state: JobState, event: JobEvent): JobState? = transitions.getValue(state)[event]
