package com.ta7weel.core.files

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlin.time.Duration.Companion.days
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StagingAreaTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val root by lazy { File(temporary.root, "staging") }
    private var usable = 1024 * MB
    private var now = System.currentTimeMillis()
    private val staging by lazy { StagingArea(root, { usable }, { now }, Dispatchers.IO) }

    private fun input(content: InputStream, size: Long? = null) =
        InputFile(Uri.EMPTY, "photo.jpg", size, FileFormat.Jpeg) { content }

    private suspend fun copyIn(jobId: String, input: InputFile, onBytes: (Long) -> Unit = {}) =
        staging.folder(jobId).copyIn(input, input.open(), onBytes = onBytes)

    /** As long as it is told to be, without holding it in memory. */
    private class Endless(private val length: Long, private val onRead: (Long) -> Unit = {}) : InputStream() {
        private var sent = 0L

        override fun read() = error("Not used")

        override fun read(buffer: ByteArray, offset: Int, count: Int): Int {
            onRead(sent)
            if (sent >= length) return -1
            sent += count
            return count
        }
    }

    @Test
    fun copiesTheInputUnderANameOfItsOwn() = runBlocking {
        val content = ByteArray(700_000) { it.toByte() }
        var reported = 0L
        val copy = copyIn("job-1", input(content.inputStream(), content.size.toLong())) { reported = it }
        assertArrayEquals(content, copy.readBytes())
        assertEquals(File(root, "job-1"), copy.parentFile)
        assertEquals("jpg", copy.extension)
        assertFalse("photo" in copy.name)
        assertEquals(content.size.toLong(), reported)
        assertEquals(copy, staging.inputOf("job-1"))
        assertNull(staging.inputOf("job-2"))
    }

    @Test
    fun beginningAnewKeepsOnlyTheInput() = runBlocking {
        val copy = copyIn("job-1", input(ByteArray(10).inputStream()))
        val folder = staging.folder("job-1")
        folder.newFile(FileFormat.Mp4).writeText("half a video")
        File(folder.directory, "frames").apply { mkdir() }.resolve("1").writeText("a picture")
        folder.clearResults()
        assertEquals(listOf(copy), folder.directory.listFiles().orEmpty().toList())
    }

    @Test
    fun severalInputsKeepTheirOrder() = runBlocking {
        val folder = staging.folder("job-1")
        repeat(12) { place -> folder.copyIn(input("$place".byteInputStream()), "$place".byteInputStream(), place) }
        assertEquals(List(12) { "$it" }, staging.inputsOf("job-1").map { it.readText() })
        assertTrue(staging.inputsOf("job-1").all { FileFormat.fromName(it.name) == FileFormat.Jpeg })
    }

    @Test
    fun aHalfCopyIsNeverTakenForTheInput() = runBlocking {
        val seen = mutableListOf<File?>()
        copyIn("a", input(Endless(MB) { seen += staging.inputOf("a") }))
        assertTrue(seen.size > 1 && seen.all { it == null })
        staging.folder("b").newFile(FileFormat.Jpeg)
        assertNull("A result is not the input", staging.inputOf("b"))
    }

    @Test
    fun aJobIdCannotLeadOutOfTheFolder() {
        listOf("../a", "a/b", "", "..", "a".repeat(65)).forEach {
            assertThrows(IllegalArgumentException::class.java) { staging.folder(it) }
            assertThrows(IllegalArgumentException::class.java) { staging.delete(it) }
        }
    }

    @Test
    fun refusesWorkThatWouldFillThePhone() {
        usable = 300 * MB
        staging.requireRoomFor(100 * MB)
        val problem = assertThrows(NotEnoughSpace::class.java) { staging.requireRoomFor(101 * MB) }
        assertEquals(ErrorCode.NotEnoughSpace, problem.code)
        assertEquals(101 * MB to 100 * MB, problem.neededBytes to problem.freeBytes)
        usable = 10
        assertEquals(0, staging.freeBytes())
    }

    @Test
    fun stopsAnInputThatIsLargerThanItSaid() {
        val lying = input(Endless(Long.MAX_VALUE) { usable = 1024 * MB - it }, size = 10)
        assertThrows(NotEnoughSpace::class.java) { runBlocking { copyIn("a", lying) } }
        assertEquals("The half copy has to go", 0, File(root, "a").list()?.size)
    }

    @Test
    fun aBrokenInputLeavesNothingBehind() {
        val broken = input(Endless(MB) { if (it > 0) throw IOException("gone") })
        val problem = assertThrows(FileProblem::class.java) { runBlocking { copyIn("a", broken) } }
        assertEquals(ErrorCode.InputUnreadable, problem.code)
        assertEquals(0, File(root, "a").list()?.size)
    }

    @Test
    fun cancellingStopsTheCopyAndLeavesNothingBehind() = runBlocking {
        var ended: Throwable? = null
        launch(Dispatchers.IO) {
            val job = currentCoroutineContext()
            try {
                copyIn("a", input(Endless(Long.MAX_VALUE) { if (it > MB) job.cancel() }))
            } catch (e: CancellationException) {
                ended = e
            }
        }.join()
        assertTrue(ended is CancellationException)
        assertEquals(0, File(root, "a").list()?.size)
    }

    @Test
    fun deletesOldFoldersAndKeepsThoseStillInUse() = runBlocking {
        val old = staging.folder("old").newFile(null)
        val active = staging.folder("active").newFile(null)
        staging.folder("empty")
        now += 8.days.inWholeMilliseconds
        // A download that has been running for a week, and is still being written.
        active.setLastModified(now)

        assertEquals(2, staging.deleteOlderThan())

        assertFalse(old.exists())
        assertEquals(listOf("active"), root.list()?.toList())
        assertEquals("Nothing is a week old now", 0, staging.deleteOlderThan())
    }

    @Test
    fun cleaningUpBeforeAnythingWasStoredIsFine() = runBlocking { assertEquals(0, staging.deleteOlderThan()) }

    @Test
    fun deletesTheFolderOfAJob() {
        val file = staging.folder("a").newFile(FileFormat.Mp4)
        staging.delete("a")
        assertFalse(file.exists() || File(root, "a").exists())
    }

    private companion object {
        const val MB = 1024L * 1024
    }
}
