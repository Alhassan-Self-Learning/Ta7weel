package com.ta7weel.core.files

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.FolderProblem
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Opens Android's folder picker and hands the answer to the test. */
class FolderPickerActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            @Suppress("DEPRECATION")
            startActivityForResult(request(), 1)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        data?.data?.let(picked::add)
        finish()
    }

    companion object {
        const val FOLDER = "Documents/Ta7weelTest"
        val picked = LinkedBlockingQueue<Uri>()

        fun request(): Intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).putExtra(
            DocumentsContract.EXTRA_INITIAL_URI,
            DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:$FOLDER")
        )
    }
}

/** A folder picked in Android's own picker, with a permission Android really gives and takes away. */
@RunWith(AndroidJUnit4::class)
class RealFolderTest {
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val publisher = Publisher(context)
    private val path = FolderPickerActivity.FOLDER
    private val content = ByteArray(8 * 1024 * 1024) { it.toByte() }

    @Before
    fun setUp() {
        // Google's image for automated tests leaves the picker out.
        val picker = FolderPickerActivity.request().resolveActivity(context.packageManager)
        assumeTrue("This Android has no folder picker", picker != null)
        shell("rm -rf /storage/emulated/0/$path")
        shell("mkdir -p /storage/emulated/0/$path")
        deleteEverything("Movies/Ta7weel/")
    }

    @After
    fun tearDown() {
        context.contentResolver.persistedUriPermissions.forEach { publisher.releaseAccess(it.uri) }
        shell("rm -rf /storage/emulated/0/$path")
        deleteEverything("Movies/Ta7weel/")
    }

    private fun pick(): Uri {
        FolderPickerActivity.picked.clear()
        context.startActivity(
            Intent(context, FolderPickerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        press("(?i)(use this folder|allow access to .*)")
        press("(?i)allow")
        val folder = FolderPickerActivity.picked.poll(20, TimeUnit.SECONDS)
        assertNotNull("The picker gave no folder", folder)
        return checkNotNull(folder).also(publisher::keepAccess)
    }

    private fun press(text: String) {
        val button = device.wait(Until.findObject(By.text(Pattern.compile(text)).enabled(true)), 30_000)
        assertNotNull("No button with the text $text", button)
        button.click()
    }

    private fun publish(folder: Uri) = runBlocking {
        publisher.publish(FinishedFile(finishedFile(content), "رحلة.mkv", FileFormat.Mp4), folder)
    }

    @Test
    fun savesThereUntilTheFolderIsLost() {
        val folder = pick()
        assertEquals("رحلة.mp4", publish(folder).name)
        assertEquals("رحلة (1).mp4", publish(folder).name)
        assertEquals(setOf("رحلة.mp4", "رحلة (1).mp4"), filesOnDisk(path).toSet())
        assertEquals(emptyMap<String, Uri>(), visibleFiles("Movies/Ta7weel/"))

        shell("rm -rf /storage/emulated/0/$path")
        assertEquals(FolderProblem.NotFound, runBlocking { publisher.findProblem(folder) })
        val fallback = publish(folder)
        assertEquals(FolderProblem.NotFound, fallback.folderProblem)
        assertEquals(setOf("رحلة.mp4"), visibleFiles("Movies/Ta7weel/").keys)

        publisher.releaseAccess(folder)
        assertEquals(FolderProblem.AccessLost, publish(folder).folderProblem)
    }

    @Test
    fun beingKilledLeavesOnlyAHiddenFile() {
        val folder = pick()
        DyingPublisherService.publishAndDie(finishedFile(content), "رحلة.mkv", content.size / 2L, folder)
        val left = filesOnDisk(path)
        assertTrue("$left", left.isNotEmpty() && left.all { it.startsWith(".") })

        runBlocking { publisher.removeUnfinished(folder) }
        assertEquals(emptyList<String>(), filesOnDisk(path))
        assertNull(publish(folder).folderProblem)
    }
}
