package com.ta7weel.app

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.ta7weel.core.designsystem.theme.Ta7weelTheme
import com.ta7weel.core.jobs.CountingOptions
import com.ta7weel.core.jobs.CountingWork
import com.ta7weel.core.jobs.JobSystemOwner
import com.ta7weel.core.jobs.JobWork
import com.ta7weel.core.jobs.NewJob
import com.ta7weel.core.jobs.countingJob
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.JobKind
import com.ta7weel.core.settings.LanguageSettings
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.DownloadOptions
import java.io.File
import kotlinx.coroutines.launch

internal fun testJobsOpener(context: Context): (() -> Unit)? =
    { context.startActivity(Intent(context, TestJobsActivity::class.java)) }

internal fun testWorks(): Set<JobWork> = setOf(CountingWork())

/** What a group of made-up jobs does. */
data class TestJobs(
    val kind: JobKind,
    val seconds: Int,
    val count: Int,
    val ending: Ending,
    /** A file the jobs pretend to read, for the drill that deletes it. */
    val input: Uri? = null,
    val name: String = "test"
) {
    enum class Ending { Good, Fails, Reconnects }

    fun jobs() = (1..count).map { number ->
        countingJob(
            kind = kind,
            name = if (kind == JobKind.Conversion) "$name-$number.mkv" else "$name-$number.mp4",
            options = CountingOptions(
                seconds = seconds,
                failWith = ErrorCode.DamagedFile.takeIf { ending == Ending.Fails },
                failingTries = if (ending == Ending.Reconnects) 2 else 0
            )
        ).copy(inputUri = input)
    }
}

/**
 * Starts jobs that only count, real conversions, and downloads from a server of the tests.
 *
 * The failure drills (job_drills.py and download_drills.py in .github/scripts) start it with the values already
 * filled in. Only adb and the app itself can open it, because the manifest asks callers for a permission that other
 * apps never get.
 */
class TestJobsActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(LanguageSettings.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null && intent.hasExtra(SECONDS)) {
            start(
                TestJobs(
                    kind = JobKind.valueOf(intent.getStringExtra(KIND) ?: JobKind.Conversion.name),
                    seconds = intent.getIntExtra(SECONDS, 0),
                    count = intent.getIntExtra(COUNT, 1),
                    ending = TestJobs.Ending.Good,
                    input = intent.getStringExtra(INPUT)?.let(::createInput),
                    name = intent.getStringExtra(NAME) ?: "test"
                )
            )
        }
        if (savedInstanceState == null) intent.getStringExtra(VIDEO)?.let(::convert)
        if (savedInstanceState == null) intent.getStringExtra(LINK)?.let(::download)
        setContent {
            Ta7weelTheme {
                TestJobsScreen(
                    onBack = ::finish,
                    onStart = ::start,
                    onFillLibrary = {
                        change { if (it.fill()) R.string.test_library_filled else R.string.test_library_no_photo }
                    },
                    onEmptyLibrary = {
                        change {
                            it.empty()
                            R.string.test_library_emptied
                        }
                    }
                )
            }
        }
    }

    private fun change(how: suspend (TestLibrary) -> Int) {
        lifecycleScope.launch {
            Toast.makeText(this@TestJobsActivity, how(TestLibrary(applicationContext)), Toast.LENGTH_LONG).show()
        }
    }

    private fun start(jobs: TestJobs) = submit(jobs.jobs())

    /**
     * Real conversions that take a while, of a video that the drill has put into the private folder of the app. The
     * app refuses to read from there, as it must, so the video goes to the downloads first.
     */
    private fun convert(video: String) {
        // A new name each time. Android 10 remembers a file that the drills have deleted, and refuses the same name.
        val name = "drill-input-${System.currentTimeMillis()}-$video"
        val input = checkNotNull(createInput(name, File(filesDir, video).readBytes())) { "Android did not take $name" }
        val target = FileFormat.valueOf(intent.getStringExtra(TARGET) ?: FileFormat.Mp4.name)
        val options = when (target) {
            FileFormat.Mp4 -> ConversionOptions(shortestSide = 480)
            else -> ConversionOptions(longestSide = 720, framesPerSecond = 25)
        }
        submit(
            List(intent.getIntExtra(COUNT, 1)) { number ->
                NewJob(
                    kind = JobKind.Conversion,
                    inputName = intent.getStringExtra(NAME) + "-$number".takeIf { number > 0 }.orEmpty() + ".mp4",
                    inputUri = input,
                    sourceFormat = FileFormat.Mp4,
                    targetFormat = target,
                    options = options.toJson()
                )
            }
        )
    }

    /** A real download, from a server that has only a private address. See [TestServer]. */
    private fun download(link: String) {
        TestServer.set(this, intent.getStringExtra(SERVER))
        submit(
            listOf(
                NewJob(
                    kind = JobKind.Download,
                    inputName = link.substringAfterLast('/'),
                    sourceLink = link,
                    options = DownloadOptions(allowHttp = true).toJson()
                )
            )
        )
    }

    private fun submit(jobs: List<NewJob>) {
        lifecycleScope.launch {
            (application as JobSystemOwner).jobSystem.submit(getString(R.string.test_jobs_batch), jobs)
            startActivity(MainActivity.showJobs(this@TestJobsActivity))
            finish()
        }
    }

    private fun createInput(name: String, content: ByteArray = "input".encodeToByteArray()): Uri? {
        val values = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, name) }
        return contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)?.also { uri ->
            contentResolver.openOutputStream(uri)?.use { it.write(content) }
        }
    }

    private companion object {
        const val KIND = "kind"
        const val SECONDS = "seconds"
        const val COUNT = "count"
        const val INPUT = "input"
        const val NAME = "name"
        const val VIDEO = "video"
        const val TARGET = "target"
        const val LINK = "link"
        const val SERVER = "server"
    }
}
