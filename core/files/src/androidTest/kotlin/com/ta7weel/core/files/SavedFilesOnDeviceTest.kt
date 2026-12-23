package com.ta7weel.core.files

import android.app.Activity
import android.content.Intent
import android.content.IntentSender
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.ta7weel.core.model.FileFormat
import java.io.ByteArrayOutputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Shows Android's own question and hands the answer to the test. */
class ConsentActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val sender = question
        if (savedInstanceState == null && sender != null) {
            @Suppress("DEPRECATION")
            startIntentSenderForResult(sender, 1, null, 0, 0, 0)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        answers += resultCode == RESULT_OK
        finish()
    }

    companion object {
        var question: IntentSender? = null
        val answers = LinkedBlockingQueue<Boolean>()
    }
}

/** What the library does with files that are saved already, on a real Android. */
@RunWith(AndroidJUnit4::class)
class SavedFilesOnDeviceTest {
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val publisher = Publisher(context)
    private val saved = publisher.saved
    private val picture = ByteArrayOutputStream().use {
        Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it)
        it.toByteArray()
    }

    @Before
    @After
    fun startClean() {
        deleteEverything(FOLDER)
        shell("rm -rf /storage/emulated/0/$FOREIGN")
    }

    private fun publish(name: String): PublishedFile = runBlocking {
        publisher.publish(FinishedFile(finishedFile(picture), name, FileFormat.Jpeg))
    }

    private fun missing(vararg files: Uri) = runBlocking { saved.findMissing(files.toList()) }

    @Test
    fun aFileDeletedByAnotherAppIsMissing() {
        val stays = publish("a.png").uri
        val goes = publish("b.png").uri
        assertEquals(mapOf(stays to false, goes to false), missing(stays, goes))
        shell("rm /storage/emulated/0/${FOLDER}b.jpg")
        assertEquals(mapOf(stays to false, goes to true), missing(stays, goes))
        val result = runBlocking { saved.delete(listOf(goes)) }
        assertEquals("It is gone already, and that needs no question", listOf(goes), result.deleted)
    }

    @Test
    fun ownFilesAreDeletedWithoutAQuestion() {
        val files = List(3) { publish("$it.png").uri }
        val result = runBlocking { saved.delete(files) }
        assertEquals(files to null, result.deleted to result.consent)
        assertEquals(emptyList<String>(), filesOnDisk(FOLDER))
    }

    @Test
    fun renamingKeepsTheAddressAndNeverReplacesAnotherFile() {
        val file = publish("a.png").uri
        publish("رحلة.png")
        val result = runBlocking { saved.rename(file, "رحلة.jpg") }
        assertEquals(ChangeResult.Done(file, "رحلة (1).jpg"), result)
        assertEquals(setOf("رحلة.jpg", "رحلة (1).jpg"), filesOnDisk(FOLDER).toSet())
        assertEquals(mapOf(file to false), missing(file))
    }

    /** After a reinstall, Android treats every file from before like one of another app. */
    private fun foreignPicture(name: String): Uri {
        shell("mkdir -p /storage/emulated/0/$FOREIGN")
        shell("cp /storage/emulated/0/$FOLDER$SOURCE.jpg /storage/emulated/0/$FOREIGN/$name")
        val scanned = CompletableFuture<Uri?>()
        MediaScannerConnection.scanFile(context, arrayOf("/storage/emulated/0/$FOREIGN/$name"), null) { _, uri ->
            scanned.complete(uri)
        }
        return checkNotNull(scanned.get(30, TimeUnit.SECONDS)) { "Android did not find $name" }
    }

    private fun answer(consent: ConsentRequest, button: String): Boolean {
        ConsentActivity.answers.clear()
        ConsentActivity.question = consent.sender
        context.startActivity(Intent(context, ConsentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val found = device.wait(Until.findObject(By.text(Pattern.compile(button)).enabled(true)), 30_000)
        assertNotNull("Android's question has no button $button", found)
        found.click()
        return checkNotNull(ConsentActivity.answers.poll(30, TimeUnit.SECONDS)) { "No answer came back" }
    }

    @Test
    fun aFileOfAnotherAppIsDeletedOnlyAfterAndroidAsked() {
        publish("$SOURCE.png")
        val files = listOf(foreignPicture("one.jpg"), foreignPicture("two.jpg"))
        val first = runBlocking { saved.delete(files) }
        assertEquals("Nothing is gone before the answer", 2, filesOnDisk(FOREIGN).size)
        val refused = checkNotNull(first.consent) { "No question. Refused: ${first.refused}" }
        assertEquals(false, answer(refused, "(?i)(deny|don.t allow|cancel)"))
        assertEquals(2, filesOnDisk(FOREIGN).size)

        var left = files
        var questions = 0
        while (left.isNotEmpty()) {
            val result = runBlocking { saved.delete(left) }
            val consent = result.consent
            if (consent == null) {
                assertEquals("$left", left.toSet(), result.deleted.toSet())
                break
            }
            assertTrue("Still asking after $questions questions", questions++ < files.size)
            assertEquals(true, answer(consent, "(?i)(allow|delete)"))
            left = if (consent.completes) result.afterwards else consent.files + result.afterwards
        }
        // Android 10 has no question for a group.
        assertEquals(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) 1 else 2, questions)
        assertEquals(emptyList<String>(), filesOnDisk(FOREIGN))
    }

    private companion object {
        const val FOLDER = "Pictures/Ta7weel/"
        const val FOREIGN = "Pictures/Ta7weelBefore"
        const val SOURCE = "source"
    }
}
