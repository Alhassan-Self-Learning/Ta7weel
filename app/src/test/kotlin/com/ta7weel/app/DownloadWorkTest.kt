package com.ta7weel.app

import com.ta7weel.core.jobs.RetryLater
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.network.WebProblem
import com.ta7weel.source.social.SocialProblem
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** The parts that need no server. DownloadOnDeviceTest runs the whole of it. */
@OptIn(ExperimentalCoroutinesApi::class)
class DownloadWorkTest {
    @Test
    fun onlyWhatCanSucceedIsTriedAgain() {
        val busy = WebProblem(ErrorCode.ServerProblem, "Busy", canRetry = true, retryAfter = 9.seconds)
        val later = jobProblem(busy, gained = 0, canContinue = true) as RetryLater
        assertEquals(9.seconds, later.after)
        assertEquals(true to false, later.canContinue to later.gotFurther)
        val gone = jobProblem(WebProblem(ErrorCode.LinkExpired, "Gone"), gained = 9_000_000, canContinue = true)
        assertFalse(gone is RetryLater)
        assertEquals(ErrorCode.LinkExpired, gone.code)
    }

    @Test
    fun aFewBytesAreNoProgress() {
        val broken = WebProblem(ErrorCode.ServerProblem, "Broken", canRetry = true)
        assertFalse((jobProblem(broken, gained = 1_000, canContinue = true) as RetryLater).gotFurther)
        assertEquals(true, (jobProblem(broken, gained = 5_000_000, canContinue = true) as RetryLater).gotFurther)
    }

    @Test
    fun troubleOfTheConnectionIsNotTheFaultOfTheFile() {
        val broken = WebProblem(ErrorCode.ServerProblem, "Broken", canRetry = true, isPassing = true)
        val refused = WebProblem(ErrorCode.ServerProblem, "The server answered 503", canRetry = true)
        fun isPassing(problem: WebProblem, hasBegun: Boolean) =
            (jobProblem(problem, gained = 0, canContinue = hasBegun, hasBegun) as RetryLater).isPassing
        assertEquals(true, isPassing(broken, hasBegun = false))
        assertEquals(true, isPassing(refused, hasBegun = true))
        assertEquals("Nothing says that there is a file", false, isPassing(refused, hasBegun = false))
    }

    @Test
    fun aPostOnlyGivesUpWhenThereIsNothingToLose() {
        fun of(kind: SocialProblem.Kind, hasBegun: Boolean = true) =
            problemOf(SocialProblem(kind, ""), hasBegun).run { canRetry to isPassing }
        assertEquals(true to true, of(SocialProblem.Kind.Connection))
        assertEquals(true to true, of(SocialProblem.Kind.Busy, hasBegun = false))
        assertEquals(true to false, of(SocialProblem.Kind.Broken))
        assertEquals(false to false, of(SocialProblem.Kind.Broken, hasBegun = false))
        assertEquals(true to false, of(SocialProblem.Kind.Ended, hasBegun = false))
        assertEquals(false to false, of(SocialProblem.Kind.Gone))
    }

    private val broken = WebProblem(ErrorCode.ServerProblem, "Broken", canRetry = true, isPassing = true)

    @Test
    fun aBrokenConnectionIsPickedUpAtOnceAsLongAsMoreArrives() = runTest {
        var gained = 0L
        val answer = steadily({ gained }) {
            gained += 1_000_000
            if (gained < 50_000_000) throw broken
            "whole"
        }
        assertEquals("whole", answer)
        assertEquals("Each time after a second", 49_000, currentTime)
    }

    @Test
    fun aConnectionThatBringsNothingIsLeftToTheQueue() = runTest {
        var tries = 0
        val failure = runCatching {
            steadily({ 0 }) {
                tries++
                throw broken
            }
        }
        assertEquals(broken, failure.exceptionOrNull())
        assertEquals(3, tries)
    }

    /** A server that cannot send the rest sends everything again, and that can be a gigabyte. */
    @Test
    fun theSameFileIsNotLoadedForHours() = runTest {
        val distance = Distance(before = 0)
        var loads = 0
        val failure = runCatching {
            steadily(distance::gained, { !distance.startsOver }) {
                loads++
                listOf(0L, 100_000_000L, 200_000_000L).forEach(distance::reached)
                throw broken
            }
        }
        assertEquals(broken, failure.exceptionOrNull())
        assertEquals(2, loads)
        fun later(startsOver: Boolean) =
            jobProblem(broken, 0, canContinue = true, hasBegun = true, startsOver) as RetryLater
        assertEquals(false to true, later(startsOver = true).isPassing to later(startsOver = false).isPassing)
    }

    @Test
    fun onlyNewBytesAreProgress() {
        val again = Distance(before = 5_000_000)
        listOf(0L, 5_000_000L).forEach(again::reached)
        assertEquals(0L to true, again.gained to again.startsOver)
        val further = Distance(before = 5_000_000)
        // The last piece before the end of the app was not written down any more, or was lost.
        listOf(4_900_000L, 9_000_000L).forEach(further::reached)
        assertEquals(4_000_000L to false, further.gained to further.startsOver)
    }

    @Test
    fun theNameIsCleanAndSaysWhatTheFileIs() {
        assertEquals("Lecture 1.mp4", downloadName("Lecture 1.mp4", "get.php"))
        assertEquals("get", downloadName(null, "get.php"))
        assertEquals("etc_passwd", downloadName("../../etc/passwd", "a"))
        assertEquals("files.example.org", downloadName(null, "files.example.org"))
    }
}
