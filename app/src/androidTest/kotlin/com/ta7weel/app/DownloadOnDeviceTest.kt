package com.ta7weel.app

import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.provider.MediaStore
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ta7weel.core.jobs.JobSnapshot
import com.ta7weel.core.jobs.NewJob
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.JobKind
import com.ta7weel.core.model.JobState
import com.ta7weel.engine.api.DownloadOptions
import com.ta7weel.engine.api.PickedFile
import java.io.File
import java.io.FileNotFoundException
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.random.Random
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The whole way of a download with the real app: job system, engine, Android's media code and shared storage.
 *
 * The server runs inside the test. What needs a restart or another network is in .github/scripts/download_drills.py.
 */
@RunWith(AndroidJUnit4::class)
class DownloadOnDeviceTest {
    private val application = ApplicationProvider.getApplicationContext<Ta7weelApplication>()
    private val jobs = application.jobSystem
    private val server = MockWebServer()
    private val asked = CopyOnWriteArrayList<String>()
    private val film = byteArrayOf(0, 0, 0, 16) + "ftypisom".encodeToByteArray() + Random(1).nextBytes(3_000_000)

    /** Changes the text of the lists of a stream. */
    private var change: (String) -> String = { it }

    /** Android gives a transfer its time only while the app is visible, as when a user starts it. */
    private lateinit var app: ActivityScenario<MainActivity>

    @Before
    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                asked += path
                return answer(path)
            }
        }
        server.start()
        TestServer.set(application, "127.0.0.1")
        app = ActivityScenario.launch(MainActivity::class.java)
    }

    @After
    fun close() {
        app.close()
        TestServer.set(application, null)
        server.close()
    }

    private fun answer(path: String): MockResponse = when (path) {
        "/film.mp4" -> MockResponse.Builder().body(Buffer().write(film)).build()

        "/to-youtube" -> MockResponse.Builder().code(302)
            .setHeader("Location", "https://www.youtube.com/watch?v=1").build()

        "/to-home" -> MockResponse.Builder().code(302).setHeader("Location", "http://192.168.1.1/film.mp4").build()

        else -> try {
            val bytes = InstrumentationRegistry.getInstrumentation().context.assets.open(path.drop(1))
                .use { it.readBytes() }
            val isList = path.endsWith(".m3u8") || path.endsWith(".mpd")
            val body = if (isList) change(bytes.decodeToString()).encodeToByteArray() else bytes
            MockResponse.Builder().body(Buffer().write(body)).build()
        } catch (_: FileNotFoundException) {
            MockResponse.Builder().code(404).build()
        }
    }

    private suspend fun submit(
        path: String,
        isPrivate: Boolean = false,
        name: String = path.substringAfterLast('/'),
        picked: PickedFile? = null
    ): String = jobs.submit(
        "Device test",
        listOf(
            NewJob(
                kind = JobKind.Download,
                inputName = name,
                sourceLink = "http://${TestServer.HOST}:${server.port}$path",
                options = DownloadOptions(allowHttp = true, picked = picked).toJson(),
                isPrivate = isPrivate
            )
        )
    )

    private fun download(path: String) = finish { submit(path) }

    private fun finish(submit: suspend () -> String): JobSnapshot = runBlocking {
        val batch = submit()
        val ended = setOf(JobState.Done, JobState.Failed, JobState.Paused)
        val done = withTimeoutOrNull(2.minutes) {
            jobs.jobs.first { all -> all.any { it.job.batchId == batch && it.job.state in ended } }
        }
        checkNotNull(done) { "Asked for $asked. Not done: ${jobs.jobs.first().map { it.job }}" }
            .first { it.job.batchId == batch }
    }

    private fun assertDone(done: JobSnapshot): Uri {
        assertEquals("${done.job}", JobState.Done, done.job.state)
        return Uri.parse(done.outputs.single().uri)
    }

    @Test
    fun aFileArrivesCompleteAndUnderItsName() {
        val done = download("/film.mp4")
        val file = assertDone(done)
        assertEquals("Movies/Ta7weel", done.outputs.single().folder)
        assertEquals(FileFormat.Mp4 to film.size.toLong(), done.job.targetFormat to done.job.inputSize)
        val saved = checkNotNull(application.contentResolver.openInputStream(file)).use { it.readBytes() }
        application.contentResolver.delete(file, null, null)
        assertArrayEquals(film, saved)
    }

    /** The post was asked already, so only the file itself is. It gets the name from the list. */
    @Test
    fun aFileFromAPostIsAskedForOnce() {
        val author = PickedFile("Ann", "CC BY 4.0")
        val done = finish { submit("/film.mp4", name = "Ann - Holiday.mp4", picked = author) }
        application.contentResolver.delete(assertDone(done), null, null)
        assertEquals("Ann - Holiday.mp4", done.outputs.single().name)
        assertEquals(listOf("/film.mp4"), asked.toList())
        assertEquals(author, DownloadOptions.fromJson(done.job.options)?.picked)
    }

    /** Android's own media code has to be able to read the file that was put together. */
    private fun assertPlays(file: Uri, vararg types: String) {
        val extractor = MediaExtractor()
        extractor.setDataSource(application, file, null)
        val formats = (0 until extractor.trackCount).map(extractor::getTrackFormat)
        assertEquals(types.toSet(), formats.map { it.getString(MediaFormat.KEY_MIME) }.toSet())
        formats.forEach { assertTrue("$it", it.getLong(MediaFormat.KEY_DURATION) in 5_500_000..6_500_000) }
        formats.indices.forEach(extractor::selectTrack)
        var samples = 0
        while (extractor.sampleSize > 0) {
            samples++
            if (!extractor.advance()) break
        }
        assertTrue("Only $samples samples", samples > 100)
        extractor.release()
        application.contentResolver.delete(file, null, null)
    }

    @Test
    fun streamsBecomeOneFileThatPlays() {
        listOf("/ts/index.m3u8", "/hls/index.m3u8", "/dash/index.mpd").forEach { path ->
            assertPlays(assertDone(download(path)), "video/avc", "audio/mp4a-latm")
        }
        assertPlays(assertDone(download("/hls/sound.m3u8")), "audio/mp4a-latm")
    }

    @Test
    fun anEncryptedStreamIsRefusedBeforeAnyPart() {
        change = { it.replaceFirst("#EXTINF", "#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\"\n#EXTINF") }
        val failed = download("/ts/index.m3u8").job
        assertEquals(JobState.Failed to ErrorCode.ProtectedStream, failed.state to failed.errorCode)
        assertEquals(setOf("/ts/index.m3u8"), asked.toSet())
        // The job system clears its folder right after it has written down the reason.
        val folder = File(application.filesDir, "staging/${failed.id}")
        runBlocking { withTimeout(10.seconds) { while (folder.exists()) delay(50) } }
    }

    @Test
    fun redirectsToRefusedPlacesEndThere() {
        assertEquals(ErrorCode.RestrictedPlatform, download("/to-youtube").job.errorCode)
        assertEquals(ErrorCode.PrivateAddress, download("/to-home").job.errorCode)
    }

    @Test
    fun aPrivateDownloadLeavesOnlyItsFile() = runBlocking {
        val before = jobs.jobs.first().map { it.job.id }.toSet()
        submit("/film.mp4", isPrivate = true)
        withTimeout(1.minutes) {
            while (jobs.jobs.first().any { it.job.id !in before }) delay(100)
        }
        assertFalse(asked.isEmpty())
        // The notice at the end comes before the entry goes.
        delay(1.seconds)
        assertEquals(before, jobs.jobs.first().map { it.job.id }.toSet())
        val videos = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val name = "${MediaStore.Video.Media.DISPLAY_NAME} = ?"
        assertEquals("The file was saved", 1, application.contentResolver.delete(videos, name, arrayOf("film.mp4")))
    }
}
