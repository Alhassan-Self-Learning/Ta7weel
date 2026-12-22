package com.ta7weel.core.files

import android.net.Uri
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.model.FileFormat
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class KilledWhilePublishingTest {
    private val folder = "Movies/Ta7weel/"
    private val content = ByteArray(8 * 1024 * 1024) { it.toByte() }

    @Before
    @After
    fun startClean() = deleteEverything(folder)

    @Test
    fun atTenPercent() = killAt(0.1)

    @Test
    fun atHalf() = killAt(0.5)

    @Test
    fun atNinetyNinePercent() = killAt(0.99)

    /** Every byte is there, but Android has not been told that the file is complete. */
    @Test
    fun justBeforeTheEnd() = killAt(1.0)

    private fun killAt(share: Double) {
        val file = finishedFile(content)
        DyingPublisherService.publishAndDie(file, "Lecture.mkv", (content.size * share).toLong())

        assertEquals("Ta7weel sees a partial file", emptyMap<String, Uri>(), visibleFiles(folder))
        val seen = shell("content query --uri content://media/external/video/media --projection _display_name")
        assertFalse("Other apps see a partial file: $seen", "Lecture" in seen)
        val onDisk = filesOnDisk(folder)
        assertTrue("The process died before it wrote anything", onDisk.isNotEmpty())
        // Android 10 hides unfinished files from apps, but gives them no hidden name.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            assertTrue("A partial file is not hidden: $onDisk", onDisk.all { it.startsWith(".") })
        }

        // The next start of the app cleans up, and the job can be repeated.
        val publisher = Publisher(context)
        runBlocking { publisher.removeUnfinished() }
        assertEquals("Something was left behind", emptyList<String>(), filesOnDisk(folder))
        val published = runBlocking { publisher.publish(FinishedFile(file, "Lecture.mkv", FileFormat.Mp4)) }
        assertEquals("Lecture.mp4", published.name)
        assertEquals(setOf("Lecture.mp4"), visibleFiles(folder).keys)
    }
}
