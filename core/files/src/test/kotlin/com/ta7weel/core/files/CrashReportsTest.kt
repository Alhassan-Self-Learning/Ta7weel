package com.ta7weel.core.files

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CrashReportsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val reports = CrashReports(context)
    private val before = Thread.getDefaultUncaughtExceptionHandler()
    private val passedOn = mutableListOf<Throwable>()

    @Before
    fun standInForAndroid() = Thread.setDefaultUncaughtExceptionHandler { _, problem -> passedOn += problem }

    @After
    fun putBack() = Thread.setDefaultUncaughtExceptionHandler(before)

    private fun crash(problem: Throwable) =
        checkNotNull(Thread.getDefaultUncaughtExceptionHandler()).uncaughtException(Thread.currentThread(), problem)

    private fun report() = checkNotNull(reports.read()).text

    @Test
    fun `a crash leaves a report and goes on to Android`() {
        reports.install()
        val problem = IllegalStateException("x")
        crash(problem)
        assertSame(problem, passedOn.single())
        assertTrue(
            report(),
            "java.lang.IllegalStateException\n\tat com.ta7weel.core.files.CrashReportsTest" in report()
        )
        assertTrue(report(), "Android " in report())
    }

    /** An exception about a file or a link says its name, and that is nobody's business. */
    @Test
    fun `what an exception says is not in the report`() {
        val inner = java.io.FileNotFoundException("/storage/emulated/0/Download/salary.pdf")
        val problem = IllegalStateException("https://example.org/private?token=1", inner)
        problem.addSuppressed(IllegalArgumentException("holiday.jpg"))
        reports.save(problem)
        assertTrue(report(), "Caused by: java.io.FileNotFoundException" in report())
        listOf("salary", "storage", "example.org", "token", "holiday").forEach { assertFalse(it, it in report()) }
    }

    @Test
    fun `the user is asked once about each report`() {
        assertFalse(reports.shouldAsk())
        reports.save(IllegalStateException())
        assertTrue(reports.shouldAsk())
        assertFalse(CrashReports(context).shouldAsk())
        reports.save(IllegalStateException())
        assertTrue(reports.shouldAsk())
    }

    @Test
    fun `a deleted report is gone`() {
        reports.save(IllegalStateException())
        reports.shouldAsk()
        reports.delete()
        assertNull(reports.read())
        assertFalse(reports.shouldAsk())
        assertEquals(emptyList<File>(), context.filesDir.listFiles()?.filter { "crash" in it.name })
    }

    @Test
    fun `an endless chain and an endless call stay short`() {
        fun endless(): Int = endless() + 1
        val overflow = runCatching { endless() }.exceptionOrNull() as StackOverflowError
        reports.save(overflow)
        assertTrue("${report().length}", report().length < 40_000)
        val first = IllegalStateException()
        first.initCause(IllegalArgumentException(first))
        reports.save(first)
        assertTrue("${report().length}", report().length < 200_000)
    }

    @Test
    fun `installing it twice does not make a chain`() {
        reports.install()
        CrashReports(context).install()
        crash(IllegalStateException())
        assertEquals(1, passedOn.size)
    }

    /** A crash while the storage is full must still reach Android. */
    @Test
    fun `a report that cannot be written does not hide the crash`() {
        reports.install()
        File(context.filesDir, "crash-report.txt").mkdirs()
        crash(IllegalStateException())
        assertEquals(1, passedOn.size)
        assertNull(reports.read())
    }
}
