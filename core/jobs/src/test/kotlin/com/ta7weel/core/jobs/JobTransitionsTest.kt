package com.ta7weel.core.jobs

import com.ta7weel.core.model.JobState
import org.junit.Assert.assertEquals
import org.junit.Test

class JobTransitionsTest {
    /**
     * The whole table, written out a second time by hand. A line is a state and a column is an event, in the order
     * of [JobEvent]. A dash means that the change is forbidden.
     */
    private val table = """
        |           Start    Block    Unblock  Pause   Resume  Verify     Finish  Fail    Cancel     Retry   Interrupt
        |Queued     Running  Waiting  -        Paused  -       -          -       -       Cancelled  -       -
        |Waiting    -        Waiting  Queued   Paused  -       -          -       -       Cancelled  -       -
        |Running    -        Waiting  -        Paused  -       Verifying  -       Failed  Cancelled  -       Queued
        |Paused     -        -        -        -       Queued  -          -       -       Cancelled  -       -
        |Verifying  -        -        -        Paused  -       -          Done    Failed  Cancelled  -       Queued
        |Done       -        -        -        -       -       -          -       -       -          -       -
        |Failed     -        -        -        -       -       -          -       -       -          Queued  -
        |Cancelled  -        -        -        -       -       -          -       -       -          Queued  -
    """.trimMargin().lines().map {
        it.trim().split(Regex("\\s+"))
    }

    @Test
    fun theTableNamesEveryStateAndEvent() {
        assertEquals(JobEvent.entries.map { it.name }, table.first())
        assertEquals(JobState.entries.map { it.name }, table.drop(1).map { it.first() })
    }

    @Test
    fun everyAllowedAndEveryForbiddenChange() {
        val checked = table.drop(1).flatMap { line ->
            JobEvent.entries.zip(line.drop(1)).map { (event, expected) ->
                val state = JobState.valueOf(line.first())
                assertEquals("$event while $state", expected, transition(state, event)?.name ?: "-")
            }
        }
        assertEquals(8 * 11, checked.size)
    }

    @Test
    fun aJobThatIsDoneNeverChangesAgain() =
        JobEvent.entries.forEach { assertEquals(null, transition(JobState.Done, it)) }

    @Test
    fun everyUnfinishedJobCanBeCancelled() = JobState.entries.filterNot { it.hasEnded }.forEach {
        assertEquals(JobState.Cancelled, transition(it, JobEvent.Cancel))
    }
}
