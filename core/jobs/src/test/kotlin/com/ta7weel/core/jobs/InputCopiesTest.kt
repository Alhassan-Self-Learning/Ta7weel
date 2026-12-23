package com.ta7weel.core.jobs

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.database.JobEntity
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.files.InputFile
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.JobKind
import com.ta7weel.core.model.JobState
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Shared files, whose permission ends as soon as the share sheet is closed. */
@RunWith(AndroidJUnit4::class)
class InputCopiesTest {
    /** Reads its input, and writes it into the result. */
    private class Repeating : JobWork {
        override fun handles(job: JobEntity) = true

        override suspend fun run(task: JobTask): List<ProducedFile> {
            val text = task.inputs.joinToString("+") { File(checkNotNull(it.path)).readText() }
            val result = task.folder.newFile(FileFormat.Txt).apply { writeText(text) }
            return listOf(ProducedFile(result, FileFormat.Txt))
        }
    }

    /** Sends its text only when it is told to, the way a cloud storage app downloads a file first. */
    private class Slow(private val text: String) : InputStream() {
        val go = CountDownLatch(1)

        @Volatile
        var closed = false
        private var sent = false

        override fun read() = error("Not used")

        override fun read(buffer: ByteArray, offset: Int, count: Int): Int {
            go.await()
            if (closed) throw IOException("Closed")
            if (sent) return -1
            sent = true
            text.encodeToByteArray().copyInto(buffer, offset)
            return text.length
        }

        override fun close() {
            closed = true
            go.countDown()
        }
    }

    private val phone = TestPhone(setOf(Repeating())).apply { startApp() }
    private val opened = CopyOnWriteArrayList<String>()

    @After
    fun close() = phone.close()

    private fun shared(name: String, open: () -> InputStream = { name.byteInputStream() }): NewJob {
        val address = "content://org.example/$name"
        // From the moment the sheet is gone, the address leads nowhere.
        phone.goneInputs += address
        val file = InputFile(Uri.parse(address), name, null, FileFormat.Txt) {
            opened += name
            open()
        }
        return NewJob(JobKind.Conversion, name, options = "{}", copyOf = file)
    }

    @Test
    fun aSharedFileIsReadAfterItsPermissionHasEnded() {
        val ids = phone.submit(*Array(50) { shared("$it.txt") })
        assertEquals("Everything is open before the sheet may close", 50, opened.size)
        ids.forEach { phone.waitFor(it, JobState.Done) }
        assertEquals((0 until 50).associate { "$it.txt" to "$it.txt" }, phone.sharedFiles())
        runBlocking { phone.within(5.seconds) { phone.stagingFiles().isEmpty() } }
    }

    private fun joined(vararg parts: NewJob) =
        parts.first().copy(inputName = "all.txt", joined = parts.drop(1).map { checkNotNull(it.copyOf) })

    @Test
    fun severalFilesBecomeOneInTheirOrder() {
        val names = List(12) { "$it.txt" }
        val (id) = phone.submit(joined(*names.map { shared(it) }.toTypedArray()))
        assertEquals(names, opened)
        phone.waitFor(id, JobState.Done)
        assertEquals(mapOf("all.txt" to names.joinToString("+")), phone.sharedFiles())
        runBlocking { phone.within(5.seconds) { phone.stagingFiles().isEmpty() } }
    }

    @Test
    fun aResultIsNeverMadeWithoutOneOfItsFiles() {
        val (gone) = phone.submit(
            joined(shared("a.txt"), shared("b.txt") { throw FileProblem(ErrorCode.InputUnreadable, "Gone") })
        )
        assertEquals(ErrorCode.InputUnreadable, phone.waitFor(gone, JobState.Paused).errorCode)
        // The app is stopped after the first of the two is complete.
        val (half) = phone.submit(joined(shared("c.txt"), shared("d.txt") { Slow("never") }))
        runBlocking { phone.within(5.seconds) { "input.000000.txt" in phone.stagingFiles() } }
        phone.restartApp()
        assertEquals(ErrorCode.InputUnreadable, phone.waitFor(half, JobState.Paused).errorCode)
        assertEquals(emptyMap<String, String>(), phone.sharedFiles())
    }

    @Test
    fun severalCompleteCopiesSurviveARestart() {
        phone.hostsAvailable = false
        val (id) = phone.submit(joined(shared("a.txt"), shared("b.txt")))
        runBlocking { phone.within(5.seconds) { "input.000001.txt" in phone.stagingFiles() } }
        phone.hostsAvailable = true
        phone.restartApp()
        phone.waitFor(id, JobState.Done)
        assertEquals(mapOf("all.txt" to "a.txt+b.txt"), phone.sharedFiles())
    }

    @Test
    fun aSlowFileDoesNotHoldUpTheSheet() {
        val slow = Slow("late")
        val (id) = phone.submit(shared("a.txt") { slow })
        phone.waitFor(id, JobState.Running)
        slow.go.countDown()
        phone.waitFor(id, JobState.Done)
        assertEquals(mapOf("a.txt" to "late"), phone.sharedFiles())
        assertTrue(slow.closed)
    }

    @Test
    fun cancellingEndsACopyThatHangs() {
        val slow = Slow("never")
        val (first, second) = phone.submit(shared("a.txt") { slow }, shared("b.txt"))
        phone.waitFor(first, JobState.Running)
        val took = measureTime { runBlocking { phone.jobs.cancel(first) } }
        assertTrue("Took $took", took < 2.seconds)
        assertTrue(slow.closed)
        phone.waitFor(second, JobState.Done)
        assertEquals(setOf("b.txt"), phone.sharedFiles().keys)
        runBlocking { phone.within(5.seconds) { phone.stagingFiles().isEmpty() } }
    }

    @Test
    fun aFileThatIsAlreadyGonePausesItsJobAndNoOther() {
        val gone = shared("a.txt") { throw FileProblem(ErrorCode.InputUnreadable, "Gone") }
        val breaks = shared("b.txt") {
            object : InputStream() {
                override fun read() = throw IOException("The other app was stopped")
            }
        }
        val (first, second, third) = phone.submit(gone, breaks, shared("c.txt"))
        assertEquals(ErrorCode.InputUnreadable, phone.waitFor(first, JobState.Paused).errorCode)
        assertEquals(ErrorCode.InputUnreadable, phone.waitFor(second, JobState.Paused).errorCode)
        phone.waitFor(third, JobState.Done)
    }

    @Test
    fun aCompleteCopySurvivesARestartOfTheApp() {
        phone.hostsAvailable = false
        val (id) = phone.submit(shared("a.txt"))
        runBlocking { phone.within(5.seconds) { "input.txt" in phone.stagingFiles() } }
        phone.hostsAvailable = true
        phone.restartApp()
        phone.waitFor(id, JobState.Done)
        assertEquals(mapOf("a.txt" to "a.txt"), phone.sharedFiles())
    }

    @Test
    fun aHalfCopyIsNotConvertedAfterARestart() {
        val (id) = phone.submit(shared("a.txt") { Slow("never") })
        phone.waitFor(id, JobState.Running)
        phone.restartApp()
        assertEquals(ErrorCode.InputUnreadable, phone.waitFor(id, JobState.Paused).errorCode)
        assertEquals(emptyMap<String, String>(), phone.sharedFiles())
    }

    @Test
    fun aFullPhoneFailsTheJobWithTheReason() {
        phone.freeBytes = 3
        val file =
            InputFile(Uri.parse("content://org.example/a"), "a.txt", 1_000, FileFormat.Txt) { "a".byteInputStream() }
        val (id) = phone.submit(NewJob(JobKind.Conversion, "a.txt", options = "{}", copyOf = file))
        assertEquals(ErrorCode.NotEnoughSpace, phone.waitFor(id, JobState.Failed).errorCode)
        runBlocking { phone.within(5.seconds) { phone.stagingFiles().isEmpty() } }
    }
}
