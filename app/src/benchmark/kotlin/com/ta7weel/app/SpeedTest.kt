package com.ta7weel.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.util.Log
import com.ta7weel.core.database.HistoryDatabase
import com.ta7weel.core.database.OutputEntity
import com.ta7weel.core.files.FinishedFile
import com.ta7weel.core.files.Publisher
import com.ta7weel.core.jobs.JobSystemOwner
import com.ta7weel.core.jobs.NewJob
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.JobKind
import com.ta7weel.core.model.JobState
import com.ta7weel.engine.api.ConversionOptions
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** [isDone] is false while the test runs. A [problem] takes the place of the time. */
internal data class SpeedResult(
    val test: SpeedTest.Test,
    val isDone: Boolean,
    val millis: Long = 0,
    val problem: String? = null
)

/** Runs the conversions that the blueprint has a goal for, as normal jobs with files as large as those of a phone. */
internal class SpeedTest(private val context: Context) {
    enum class Test(val goalMillis: Long) {
        Photo(3_000),
        Video(60_000),
        Container(20_000)
    }

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Access {
        val history: HistoryDatabase
        val publisher: Publisher
    }

    private val access = EntryPointAccessors.fromApplication(context, Access::class.java)
    private val outputs = access.history.outputs()
    private val jobs = (context as JobSystemOwner).jobSystem

    suspend fun run(show: (SpeedResult) -> Unit) {
        for (test in Test.entries) {
            show(SpeedResult(test, isDone = false))
            val samples = SpeedSamples(context)
            val result = try {
                measure(test, samples)
            } catch (e: Exception) {
                SpeedResult(test, isDone = true, problem = e.toString())
            } finally {
                samples.delete()
            }
            Log.i("Ta7weelSpeed", "${test.name}: ${result.problem ?: "${result.millis} ms"}")
            show(result)
        }
        Log.i("Ta7weelSpeed", "All conversions are done")
    }

    private suspend fun measure(test: Test, samples: SpeedSamples): SpeedResult {
        val job = when (test) {
            Test.Photo -> job(samples.photo(), FileFormat.Jpeg, FileFormat.Jpeg)
            Test.Video -> job(samples.video("minute.mp4", 60), FileFormat.Mp4, FileFormat.Mp4, shortestSide = 720)
            Test.Container -> job(samples.largeVideo("large.mp4", ONE_GIGABYTE), FileFormat.Mov, FileFormat.Mp4)
        }
        val batch = jobs.submit("Speed", listOf(job))
        val ended = jobs.jobs.first { all -> all.any { it.job.batchId == batch && it.job.state in ENDED } }
            .first { it.job.batchId == batch }
        ended.outputs.forEach {
            context.contentResolver.delete(Uri.parse(it.uri), null, null)
            outputs.delete(it.id)
        }
        val millis = (ended.job.finishedAt ?: 0) - (ended.job.startedAt ?: 0)
        val problem = if (ended.job.state == JobState.Done) null else "${ended.job.state} ${ended.job.errorCode}"
        return SpeedResult(test, isDone = true, millis, problem)
    }

    private fun job(input: Uri, source: FileFormat, target: FileFormat, shortestSide: Int? = null) = NewJob(
        kind = JobKind.Conversion,
        inputName = "speed.${source.extension}",
        inputUri = input,
        sourceFormat = source,
        targetFormat = target,
        options = ConversionOptions(shortestSide = shortestSide).toJson()
    )

    /** 5,000 entries that share 100 real pictures. */
    suspend fun fillLibrary() {
        emptyLibrary()
        val now = System.currentTimeMillis()
        val pictures = List(PICTURES) { index ->
            val file = File(context.cacheDir, "speed.jpg")
            val picture = Bitmap.createBitmap(1200, 900, Bitmap.Config.ARGB_8888)
            Canvas(picture).drawColor(Color.HSVToColor(floatArrayOf(index * 7f % 360, 0.5f, 0.8f)))
            file.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            access.publisher.publish(FinishedFile(file, "speed $now $index.jpg", FileFormat.Jpeg))
                .also { file.delete() }
        }
        outputs.insertAll(
            List(ENTRIES) {
                val picture = pictures[it % PICTURES]
                OutputEntity(
                    id = "$START$it",
                    jobId = null,
                    uri = picture.uri.toString(),
                    name = "speed $it.jpg",
                    mimeType = FileFormat.Jpeg.mimeType,
                    size = picture.size,
                    createdAt = now - it * HOUR_MILLIS,
                    folder = picture.folder
                )
            }
        )
        Log.i("Ta7weelSpeed", "The library is full")
    }

    suspend fun emptyLibrary() {
        val extra = outputs.observeAll().first().filter { it.id.startsWith(START) }
        extra.map { it.uri }.distinct().forEach { context.contentResolver.delete(Uri.parse(it), null, null) }
        outputs.deleteAll(extra.map { it.id })
    }

    companion object {
        private const val ONE_GIGABYTE = 1_000_000_000L
        private const val PICTURES = 100
        private const val ENTRIES = 5_000
        private const val START = "speed-"
        private const val HOUR_MILLIS = 3_600_000L
        private val ENDED = setOf(JobState.Done, JobState.Failed, JobState.Cancelled, JobState.Paused)

        // A turned phone must not stop the test, so it does not belong to the screen.
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val shown = MutableStateFlow(emptyList<SpeedResult>())
        private val busy = MutableStateFlow(false)
        val results: StateFlow<List<SpeedResult>> = shown.asStateFlow()
        val isBusy: StateFlow<Boolean> = busy.asStateFlow()

        fun start(context: Context, what: suspend (SpeedTest) -> Unit) {
            if (!busy.compareAndSet(expect = false, update = true)) return
            scope.launch {
                try {
                    what(SpeedTest(context.applicationContext))
                } finally {
                    busy.value = false
                }
            }
        }

        suspend fun runAll(test: SpeedTest) {
            shown.value = emptyList()
            test.run { result -> shown.value = shown.value.filter { it.test != result.test } + result }
        }
    }
}
