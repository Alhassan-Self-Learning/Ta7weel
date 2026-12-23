package com.ta7weel.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor.AutoCloseInputStream
import android.util.Log
import android.view.FrameMetrics
import android.view.Window
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.platform.graphics.HardwareRendererCompat
import com.ta7weel.core.database.HistoryDatabase
import com.ta7weel.core.database.OutputEntity
import com.ta7weel.core.files.FinishedFile
import com.ta7weel.core.files.PublishedFile
import com.ta7weel.core.files.Publisher
import com.ta7weel.core.model.FileFormat
import java.io.File
import java.io.FileNotFoundException
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The library with real files behind it. */
@RunWith(AndroidJUnit4::class)
class LibraryOnDeviceTest {
    private val application = ApplicationProvider.getApplicationContext<Ta7weelApplication>()
    private val publisher = Publisher(application)
    private val database = HistoryDatabase.open(application)
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Before
    fun startClean() = runBlocking {
        val outputs = database.outputs()
        outputs.deleteAll(outputs.observeAll().first().map { it.id })
    }

    @After
    fun close() = runBlocking {
        val outputs = database.outputs()
        val all = outputs.observeAll().first()
        all.map { it.uri }.distinct().forEach { publisher.remove(Uri.parse(it)) }
        outputs.deleteAll(all.map { it.id })
        database.close()
    }

    private fun publish(name: String, index: Int = 0): PublishedFile = runBlocking {
        val file = File(application.cacheDir, "sample.jpg")
        val picture = Bitmap.createBitmap(1200, 900, Bitmap.Config.ARGB_8888)
        Canvas(picture).drawColor(Color.HSVToColor(floatArrayOf(index * 7f % 360, 0.5f, 0.8f)))
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        publisher.publish(FinishedFile(file, name, FileFormat.Jpeg)).also { file.delete() }
    }

    private fun entry(id: String, file: PublishedFile, name: String = file.name, savedAt: Long) = OutputEntity(
        id = id,
        jobId = null,
        uri = file.uri.toString(),
        name = name,
        mimeType = FileFormat.Jpeg.mimeType,
        size = file.size,
        createdAt = savedAt,
        folder = file.folder
    )

    private fun shell(command: String) {
        val output = instrumentation.uiAutomation.executeShellCommand(command)
        // The command has ended when there is nothing more to read.
        AutoCloseInputStream(output).use {
            do {
                val byte = it.read()
            } while (byte >= 0)
        }
    }

    private fun openLibrary(test: (ActivityScenario<MainActivity>) -> Unit) =
        ActivityScenario.launch(MainActivity::class.java).use {
            OnScreen.waitFor("Library")
            OnScreen.click("Library")
            test(it)
        }

    /** From the tap on Library to the first file. */
    private fun openingTime(first: String): Long {
        OnScreen.waitFor("Library")
        val started = System.nanoTime()
        OnScreen.click("Library")
        OnScreen.waitFor(first, seconds = 120)
        return (System.nanoTime() - started) / 1_000_000
    }

    @Test
    fun aFileDeletedInAnotherAppIsMarkedAndCanBeRemoved() {
        // A test run that was stopped can have left a file, so the name is a new one.
        val file = publish("holiday-${System.currentTimeMillis()}.png")
        runBlocking { database.outputs().insert(entry("a", file, savedAt = System.currentTimeMillis())) }
        openLibrary { app ->
            OnScreen.waitFor(file.name)
            // Someone opens a file manager and comes back.
            app.moveToState(Lifecycle.State.CREATED)
            shell("rm /storage/emulated/0/Pictures/Ta7weel/${file.name}")
            app.moveToState(Lifecycle.State.RESUMED)
            OnScreen.waitFor("Moved or deleted")
            OnScreen.click(file.name)
            OnScreen.waitFor("Remove from list")
            OnScreen.click("Remove from list")
            OnScreen.waitFor("No files yet")
            assertEquals(emptyList<OutputEntity>(), runBlocking { database.outputs().observeAll().first() })
        }
    }

    @Test
    fun deletingAsksOnceAndRemovesTheFileFromThePhone() {
        // A test run that was stopped can have left a file, so the name is a new one.
        val file = publish("holiday-${System.currentTimeMillis()}.png")
        runBlocking { database.outputs().insert(entry("a", file, savedAt = System.currentTimeMillis())) }
        openLibrary {
            OnScreen.waitFor(file.name)
            OnScreen.click(file.name)
            OnScreen.waitFor("Delete")
            OnScreen.click("Delete")
            OnScreen.waitFor("Delete 1 file?")
            OnScreen.click("Delete", last = true)
            OnScreen.waitFor("No files yet")
            assertThrows(FileNotFoundException::class.java) {
                application.contentResolver.openInputStream(file.uri)?.close()
            }
        }
    }

    /**
     * An emulator draws without a graphics chip, so its frames say little about a phone. What it does show is the
     * work of the app itself for each frame, and whether 5,000 files are too many for it.
     */
    @Test
    fun fiveThousandFilesOpenAndScroll() {
        val pictures = List(PICTURES) { publish("photo $it.png", it) }
        val now = System.currentTimeMillis()
        val entries = List(FILES) {
            val name = "photo %04d.jpg".format(Locale.ROOT, it)
            entry("$it", pictures[it % PICTURES], name, savedAt = now - it * 3_600_000L)
        }
        runBlocking { database.outputs().insertAll(entries.take(FEW)) }
        val withFew = ActivityScenario.launch(MainActivity::class.java).use { openingTime("photo 0000.jpg") }
        runBlocking { database.outputs().insertAll(entries.drop(FEW)) }
        val frames = CopyOnWriteArrayList<LongArray>()
        val thread = HandlerThread("frames").apply { start() }
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            val work = OWN_WORK.sumOf { metrics.getMetric(it) }
            frames += longArrayOf(work, metrics.getMetric(FrameMetrics.TOTAL_DURATION))
        }
        ActivityScenario.launch(MainActivity::class.java).use { app ->
            val opened = openingTime("photo 0000.jpg")
            app.onActivity { it.window.addOnFrameMetricsAvailableListener(listener, Handler(thread.looper)) }
            val screen = application.resources.displayMetrics
            val x = screen.widthPixels / 2
            repeat(SWIPES) {
                shell("input swipe $x ${screen.heightPixels * 3 / 4} $x ${screen.heightPixels / 4} 300")
                Thread.sleep(400)
            }
            app.onActivity { it.window.removeOnFrameMetricsAvailableListener(listener) }
            thread.quitSafely()
            val texts = OnScreen.onMain { OnScreen.visibleTexts() }
            assertTrue("It did not scroll. On screen: $texts", texts.none { it == "photo 0000.jpg" })
            val times = "opened in $opened ms, and in $withFew ms with $FEW files"
            Log.i("Ta7weelTiming", "Library with $FILES files, Android ${Build.VERSION.SDK_INT}: $times")
            // On an emulator without hardware support everything takes long. The size may not make it worse.
            assertTrue("It $times", opened < maxOf(5_000, withFew * 2))
            // Google's images for automated tests lay everything out and draw nothing.
            if (!HardwareRendererCompat.isDrawingEnabled()) return@use
            assertTrue("Only ${frames.size} frames for $SWIPES swipes", frames.size > 100)
            val own = frames.map { it[0] / 1_000 }.sorted()
            val total = frames.map { it[1] / 1_000 }.sorted()
            val slow = own.count { it > FRAME_MICROS }
            Log.i(
                "Ta7weelTiming",
                "Library with $FILES files, Android ${Build.VERSION.SDK_INT}: ${own.size} frames, own work median " +
                    "${own[own.size / 2]} us, 99% ${own[own.size * 99 / 100]} us, over 16.7 ms: $slow. " +
                    "Whole frames median ${total[total.size / 2]} us, 99% ${total[total.size * 99 / 100]} us"
            )
            assertTrue("Half of the frames need ${own[own.size / 2]} us", own[own.size / 2] < FRAME_MICROS)
        }
    }

    private companion object {
        const val FILES = 5_000
        const val FEW = 60
        const val PICTURES = 200
        const val SWIPES = 25
        const val FRAME_MICROS = 16_667
        val OWN_WORK = listOf(
            FrameMetrics.INPUT_HANDLING_DURATION,
            FrameMetrics.ANIMATION_DURATION,
            FrameMetrics.LAYOUT_MEASURE_DURATION,
            FrameMetrics.DRAW_DURATION
        )
    }
}
