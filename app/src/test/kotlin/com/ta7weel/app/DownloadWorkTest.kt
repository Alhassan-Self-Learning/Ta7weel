package com.ta7weel.app

import com.ta7weel.core.jobs.RetryLater
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.network.WebProblem
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** The parts that need no server. DownloadOnDeviceTest runs the whole of it. */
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
    fun theNameIsCleanAndSaysWhatTheFileIs() {
        assertEquals("Lecture 1.mp4", downloadName("Lecture 1.mp4", "get.php"))
        assertEquals("get", downloadName(null, "get.php"))
        assertEquals("etc_passwd", downloadName("../../etc/passwd", "a"))
        assertEquals("files.example.org", downloadName(null, "files.example.org"))
    }
}
