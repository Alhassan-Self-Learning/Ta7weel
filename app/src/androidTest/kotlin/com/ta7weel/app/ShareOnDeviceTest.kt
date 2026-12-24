package com.ta7weel.app

import android.app.Activity
import android.app.Application.ActivityLifecycleCallbacks
import android.content.Intent
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ta7weel.core.jobs.JobSnapshot
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.JobState
import com.ta7weel.feature.convert.R as ConvertR
import com.ta7weel.testing.DocumentSamples
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.example.sharing.SendActivity
import org.example.sharing.SharedFiles
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A second app shares with Ta7weel, through the real Android.
 *
 * The second app is [SendActivity] and [SharedFiles]. They run in the package of the tests, which Android treats as
 * a different app with its own process, and Ta7weel gets its files only by permission.
 */
@RunWith(AndroidJUnit4::class)
class ShareOnDeviceTest {
    private val application = ApplicationProvider.getApplicationContext<Ta7weelApplication>()
    private val jobs = application.jobSystem
    private val sheets = CopyOnWriteArrayList<ShareActivity>()

    @Volatile
    private var createdAt = 0L

    private val watcher = object : ActivityLifecycleCallbacks {
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
            if (activity !is ShareActivity) return
            createdAt = SystemClock.elapsedRealtimeNanos()
            sheets += activity
        }

        override fun onActivityDestroyed(activity: Activity) {
            sheets.remove(activity)
        }

        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    }

    @Before
    fun watch() = application.registerActivityLifecycleCallbacks(watcher)

    @After
    fun closeEverything() {
        closeSheet()
        application.unregisterActivityLifecycleCallbacks(watcher)
    }

    private fun closeSheet() {
        OnScreen.onMain { sheets.forEach { it.finish() } }
        waitUntilClosed()
    }

    private fun waitUntilClosed() = OnScreen.waitUntil("The sheet is closed", 20) { sheets.isEmpty() }

    private fun share(type: String, files: List<String>? = null, text: String? = null) {
        val sender = Intent()
            .setClassName(InstrumentationRegistry.getInstrumentation().context, SendActivity::class.java.name)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(SendActivity.RECEIVER, application.packageName)
            .putExtra(SendActivity.TYPE, type)
            .putExtra(SendActivity.FILES, files?.toTypedArray())
            .putExtra(SendActivity.TEXT, text)
        application.startActivity(sender)
    }

    /**
     * Taps Convert, and checks that every photo arrived whole although the permission has ended. The result has the
     * colour of the photo it was made from, so that none can take the place of another.
     */
    private fun convertAndCheck(files: List<String>, damaged: List<String> = emptyList()) = runBlocking {
        val before = jobs.jobs.first().map { it.job.id }.toSet()
        OnScreen.waitFor("Convert to")
        OnScreen.click("Convert")
        waitUntilClosed()
        val address = SharedFiles.address(files.last())
        OnScreen.waitUntil("The permission has ended", 20) { !canOpen(address) }
        val ended = withTimeout(5.minutes) {
            jobs.jobs.first { all ->
                val new = all.filter { it.job.id !in before }
                new.size == files.size && new.all { it.job.state in ENDED }
            }.filter { it.job.id !in before }
        }
        val (done, failed) = ended.partition { it.job.state == JobState.Done }
        assertEquals(
            damaged.map { it to ErrorCode.DamagedFile },
            failed.map { it.job.inputName to it.job.errorCode }
        )
        assertEquals((files - damaged.toSet()).sorted(), done.map { it.job.inputName }.sorted())
        done.forEach(::checkAndDelete)
    }

    private fun canOpen(address: Uri) = try {
        checkNotNull(application.contentResolver.openInputStream(address)).close()
        true
    } catch (_: SecurityException) {
        false
    }

    private fun checkAndDelete(job: JobSnapshot) {
        val name = job.job.inputName
        val result = job.outputs.single()
        // JPEG becomes WebP, unless something else is chosen.
        assertEquals(name, "image/webp" to name.replace(".jpg", ".webp"), result.mimeType to result.name)
        val address = Uri.parse(result.uri)
        val picture = ImageDecoder.decodeBitmap(ImageDecoder.createSource(application.contentResolver, address)) {
                decoder,
                _,
                _
            ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        assertEquals(name, SharedFiles.WIDTH to SharedFiles.HEIGHT, picture.width to picture.height)
        val expected = SharedFiles.color(name)
        val found = picture.getPixel(SharedFiles.WIDTH / 2, SharedFiles.HEIGHT / 2)
        listOf<(Int) -> Int>(Color::red, Color::green, Color::blue).forEach {
            assertEquals(name, it(expected).toDouble(), it(found).toDouble(), 5.0)
        }
        application.contentResolver.delete(address, null, null)
    }

    /** Without this the other tests could pass because the files are open to everyone. */
    @Test
    fun theFilesAreClosedToTa7weelUntilTheyAreShared() {
        assertThrows(SecurityException::class.java) {
            application.contentResolver.openInputStream(SharedFiles.address("photo.jpg"))
        }
    }

    @Test
    fun onePhoto() {
        share("image/jpeg", listOf(SharedFiles.BIG_PHOTO))
        OnScreen.waitFor("1 photo")
        OnScreen.waitFor("WebP")
        convertAndCheck(listOf(SharedFiles.BIG_PHOTO))
    }

    /** One failure never stops the rest. */
    @Test
    fun fiftyPhotosWithOneDamaged() {
        val photos = List(49) { "photo_$it.jpg" }
        val all = photos.take(20) + SharedFiles.DAMAGED_PHOTO + photos.drop(20)
        share("image/*", all)
        OnScreen.waitFor("50 photos")
        convertAndCheck(all, damaged = listOf(SharedFiles.DAMAGED_PHOTO))
    }

    @Test
    fun aDamagedPdf() {
        share("application/pdf", listOf(SharedFiles.DAMAGED_PDF))
        OnScreen.waitFor("This PDF is damaged")
    }

    /** Taps Convert and returns the only new job once it is done. */
    private fun convertDocuments(): JobSnapshot = runBlocking {
        val before = jobs.jobs.first().map { it.job.id }.toSet()
        OnScreen.click("Convert")
        waitUntilClosed()
        withTimeout(2.minutes) {
            jobs.jobs.first { all -> all.any { it.job.id !in before && it.job.state in ENDED } }
        }.single { it.job.id !in before }.also { assertEquals(it.job.errorCode?.name, JobState.Done, it.job.state) }
    }

    @Test
    fun twoPdfsBecomeOne() {
        share("application/pdf", listOf("three-pages.pdf", "five-pages.pdf"))
        OnScreen.waitFor("2 documents")
        OnScreen.waitFor("Choose and arrange pages")
        val result = convertDocuments().outputs.single()
        assertEquals("application/pdf" to "three-pages merged.pdf", result.mimeType to result.name)
        val address = Uri.parse(result.uri)
        val pages = checkNotNull(application.contentResolver.openFileDescriptor(address, "r")).use { file ->
            PdfRenderer(file).use { it.pageCount }
        }
        assertEquals(8, pages)
        application.contentResolver.delete(address, null, null)
    }

    @Test
    fun aLockedPdfAsksForItsPassword() {
        share("application/pdf", listOf("locked.pdf"))
        OnScreen.waitFor("Unlock")
        OnScreen.type("something else")
        OnScreen.click("Unlock")
        OnScreen.waitFor("This password does not fit")
        OnScreen.type(DocumentSamples.PASSWORD)
        OnScreen.click("Unlock")
        OnScreen.waitFor("Choose and arrange pages")
        val job = convertDocuments()
        assertEquals(List(3) { "image/jpeg" }, job.outputs.map { it.mimeType })
        // The password is nowhere in what the app keeps about the job.
        assertFalse(DocumentSamples.PASSWORD in job.job.options)
        job.outputs.forEach { application.contentResolver.delete(Uri.parse(it.uri), null, null) }
    }

    private fun textOf(address: String) = Uri.parse(address).let { uri ->
        checkNotNull(application.contentResolver.openInputStream(uri)).use { it.readBytes().decodeToString() }
            .also { application.contentResolver.delete(uri, null, null) }
    }

    private fun choose(format: String) {
        OnScreen.waitFor(format)
        OnScreen.click(format)
    }

    @Test
    fun aWordFileBecomesAPdf() {
        share(SharedFiles.WORD, listOf("report.docx"))
        choose("PDF")
        val result = convertDocuments().outputs.single()
        assertEquals("application/pdf" to "report.pdf", result.mimeType to result.name)
        val address = Uri.parse(result.uri)
        val pages = checkNotNull(application.contentResolver.openFileDescriptor(address, "r")).use { file ->
            PdfRenderer(file).use { it.pageCount }
        }
        assertEquals(2, pages)
        application.contentResolver.delete(address, null, null)
    }

    @Test
    fun aWordFileBecomesText() {
        share(SharedFiles.WORD, listOf("report.docx"))
        choose("TXT")
        OnScreen.waitFor(application.getString(ConvertR.string.convert_text_only))
        val result = convertDocuments().outputs.single()
        assertEquals("text/plain" to "report.txt", result.mimeType to result.name)
        val text = textOf(result.uri)
        assertTrue(text, "هذا تقرير قصير عن الميناء، كُتب في 15 يوليو 2026." in text && "(b) in cash" in text)
    }

    @Test
    fun everySheetOfAnExcelFileBecomesATable() {
        share(SharedFiles.EXCEL, listOf("table.xlsx"))
        choose("CSV")
        OnScreen.waitFor(application.getString(ConvertR.string.convert_values_only))
        val results = convertDocuments().outputs
        assertEquals(listOf("table (1 المبيعات Sales).csv", "table (2 Small).csv"), results.map { it.name })
        assertTrue("2026-07-15 14:30:00" in textOf(results[0].uri))
        assertEquals("\uFEFF,\r\n,only cell\r\n", textOf(results[1].uri))
    }

    @Test
    fun aLinkInsideASentence() {
        share("text/plain", text = "Look at this (https://files.example.org/film.mp4), it is great!")
        OnScreen.waitFor("From \u2068files.example.org\u2069")
        OnScreen.waitFor("Download")
        closeSheet()
        share("text/plain", text = "Watch this! https://youtu.be/abc?si=1 so funny")
        OnScreen.waitFor("Save it in YouTube first")
    }

    @Test
    fun aBrokenAddress() {
        share("text/plain", text = "https://exam")
        OnScreen.waitFor("This link is not complete")
    }

    @Test
    fun theShareMenuShowsItOnlyForWhatItCanUse() {
        fun appears(type: String) = listOf(Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE).map { action ->
            val intent = Intent(action).setType(type).setPackage(application.packageName)
            application.packageManager.queryIntentActivities(intent, 0).isNotEmpty()
        }
        listOf(
            "image/jpeg",
            "image/heic",
            "image/*",
            "video/mp4",
            "audio/ogg; codecs=opus",
            "application/pdf",
            "text/plain",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        ).forEach { assertEquals(it, listOf(true, true), appears(it)) }
        listOf(
            "application/vnd.android.package-archive",
            "application/zip",
            "application/octet-stream",
            "text/x-vcard",
            "text/calendar",
            "font/ttf"
        ).forEach { assertEquals(it, listOf(false, false), appears(it)) }
    }

    /**
     * From the moment the other app shares until the sheet is up, while Ta7weel is running. With one photo the
     * choices have to be there as well. With 50 photos the sheet may first say that it is opening them.
     *
     * CI shows the times in its log. The first one is not counted, because Android then still loads the code.
     */
    @Test
    fun theSheetIsUpWithinHalfASecond() {
        val one = List(ROUNDS + 1) { measure(listOf("photo.jpg"), "1 photo") }
        val many = List(ROUNDS + 1) { measure(List(50) { "photo_$it.jpg" }, "50 photos") }
        val report = "One photo: $one. 50 photos: $many. The first of each is a warm-up."
        Log.i("Ta7weelTiming", report)
        assertTrue(report, median(one.map { it.choices }) < LIMIT_MILLIS)
        assertTrue(report, median(many.map { it.sheet }) < LIMIT_MILLIS)
    }

    private fun median(times: List<Long>) = times.drop(1).sorted()[ROUNDS / 2]

    /** Milliseconds until Android has created the screen, until there is any text in the sheet, and until the user can choose. */
    private data class Times(val created: Long, val sheet: Long, val choices: Long)

    private fun measure(files: List<String>, title: String): Times {
        val sheetAt = CompletableFuture<Long>()
        val choicesAt = CompletableFuture<Long>()
        OnScreen.onMain {
            // Runs before each new frame, so it sees what the frame before it has drawn.
            fun look(ignored: Long) {
                val texts = OnScreen.visibleTexts()
                val now = SystemClock.elapsedRealtimeNanos()
                if (texts.isNotEmpty()) sheetAt.complete(now)
                if (title in texts && "Convert to" in texts) choicesAt.complete(now)
                if (!choicesAt.isDone) Choreographer.getInstance().postFrameCallback(::look)
            }
            Choreographer.getInstance().postFrameCallback(::look)
        }
        share("image/jpeg", files)
        try {
            choicesAt.get(30, TimeUnit.SECONDS)
        } finally {
            choicesAt.cancel(false)
        }
        val sentAt = sheets.single().intent.getLongExtra(SendActivity.SENT_AT, 0)
        closeSheet()
        fun since(moment: Long) = TimeUnit.NANOSECONDS.toMillis(moment - sentAt)
        return Times(since(createdAt), since(sheetAt.get()), since(choicesAt.get()))
    }

    private companion object {
        const val ROUNDS = 5
        const val LIMIT_MILLIS = 500
        val ENDED = setOf(JobState.Done, JobState.Failed, JobState.Cancelled)
    }
}
