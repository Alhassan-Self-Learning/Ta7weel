package com.ta7weel.app

import android.app.ActivityManager
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ta7weel.core.files.InputFile
import com.ta7weel.core.jobs.JobSnapshot
import com.ta7weel.core.jobs.NewJob
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.JobKind
import com.ta7weel.core.model.JobState
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.Offer
import com.ta7weel.engine.api.Turn
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** A photo of 48 megapixels, taken with the phone upright. The smallest emulator has 2 GB of memory. */
@RunWith(AndroidJUnit4::class)
class LargePhotoTest {
    private val application = ApplicationProvider.getApplicationContext<Ta7weelApplication>()
    private val jobs = application.jobSystem
    private val assets = InstrumentationRegistry.getInstrumentation().context.assets

    private fun job(target: FileFormat, options: ConversionOptions) = NewJob(
        kind = JobKind.Conversion,
        inputName = "large.jpg",
        sourceFormat = FileFormat.Jpeg,
        targetFormat = target,
        options = options.toJson(),
        copyOf = InputFile(Uri.parse("content://org.example/large"), "large.jpg", null, FileFormat.Jpeg) {
            assets.open("large-photo.jpg")
        }
    )

    /** All at once, as a batch. The app has to decide by itself how many of them it can open together. */
    @Test
    fun aPhotoOf48MegapixelsBecomesEveryFormat() = runBlocking {
        val offer = application.planner.get().offer(listOf(FileFormat.Jpeg)) as Offer.Targets
        val work = offer.formats.map { job(it, ConversionOptions()) } +
            job(FileFormat.Jpeg, ConversionOptions(turn = Turn.Right, maxBytes = 1_000_000))
        ActivityScenario.launch(MainActivity::class.java).use {
            val started = System.nanoTime()
            val batch = jobs.submit("Large photo", work)
            val ended = withTimeout(12.minutes) {
                jobs.jobs.first { all ->
                    val own = all.filter { it.job.batchId == batch }
                    own.size == work.size && own.all { it.job.state in ENDED }
                }.filter { it.job.batchId == batch }
            }
            val seconds = (System.nanoTime() - started) / 1_000_000_000
            val phone = ActivityManager.MemoryInfo()
            application.getSystemService(ActivityManager::class.java).getMemoryInfo(phone)
            val report = ended.joinToString { job ->
                val milliseconds = (job.job.finishedAt ?: 0) - (job.job.startedAt ?: 0)
                val bytes = job.outputs.sumOf { it.size }
                "${job.job.targetFormat} ${job.job.state} ${job.job.errorCode} $bytes bytes $milliseconds ms"
            }
            Log.i(
                "Ta7weelTiming",
                "48 megapixels, Android ${Build.VERSION.SDK_INT}, ${phone.totalMem / 1_000_000} MB: $seconds s. $report"
            )
            // A failure must not leave files behind for the other tests.
            try {
                assertTrue(report, ended.all { it.job.state == JobState.Done })
                ended.forEach(::check)
            } finally {
                ended.flatMap { it.outputs }.forEach {
                    application.contentResolver.delete(Uri.parse(it.uri), null, null)
                }
            }
        }
    }

    private fun check(job: JobSnapshot) {
        val result = job.outputs.single()
        if (ConversionOptions.fromJson(job.job.options)?.turn == Turn.Right) {
            assertTrue("${result.size}", result.size <= 1_000_000)
            return
        }
        if (job.job.targetFormat == FileFormat.Pdf) {
            val pages = checkNotNull(application.contentResolver.openFileDescriptor(Uri.parse(result.uri), "r"))
                .use { file -> PdfRenderer(file).use { it.pageCount } }
            assertEquals(1, pages)
            return
        }
        // Android turned it, so what was stored upright is wide now.
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        application.contentResolver.openInputStream(Uri.parse(result.uri)).use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
        assertEquals(result.name, 8000 to 6000, bounds.outWidth to bounds.outHeight)
    }

    private companion object {
        val ENDED = setOf(JobState.Done, JobState.Failed, JobState.Cancelled)
    }
}
