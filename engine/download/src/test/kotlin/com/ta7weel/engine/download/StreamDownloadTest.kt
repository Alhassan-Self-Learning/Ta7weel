package com.ta7weel.engine.download

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.files.NotEnoughSpace
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.network.WebProblem
import java.io.File
import java.io.IOException
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.SocketEffect
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowSystemClock

@RunWith(AndroidJUnit4::class)
class StreamDownloadTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @get:Rule
    val clock = RunningClock()

    private val server = FileServer()
    private lateinit var around: Around
    private val streams by lazy {
        StreamDownload(ApplicationProvider.getApplicationContext<Context>(), around.web)
    }

    /** Changes the text of a list before it is sent. */
    private val changedLists = mutableMapOf<String, (String) -> String>()

    @Before
    fun start() {
        server.special = { request ->
            val path = request.url.encodedPath
            javaClass.getResourceAsStream("/streams$path")?.use { it.readBytes() }.let { found ->
                when {
                    found == null -> MockResponse.Builder().code(404).build()

                    path in changedLists -> MockResponse.Builder()
                        .body(changedLists.getValue(path)(found.decodeToString())).build()

                    else -> MockResponse.Builder().body(Buffer().write(found)).build()
                }
            }
        }
        server.start()
        around = Around(temporary.root, server)
    }

    @After
    fun close() = server.server.close()

    private val requested get() = server.requests.map { it.url.encodedPath }

    private suspend fun load(path: String): Downloaded.AFile {
        val request = around.request(path)
        val kind = FileTransfer(around.web).run(request, around, around) as Downloaded.AStream
        return streams.run(kind.kind, request, around)
    }

    private fun run(path: String) = runBlocking { load(path) }

    private fun fails(path: String): ErrorCode = when (val it = assertThrows(IOException::class.java) { run(path) }) {
        is WebProblem -> it.code
        is FileProblem -> it.code
        else -> throw it
    }

    /** Six seconds, with the tracks that were asked for. */
    private fun assertWhole(result: Downloaded.AFile, format: FileFormat = FileFormat.Mp4) {
        assertEquals(format, result.format)
        assertTrue("${result.durationMs}", result.durationMs!! in 5_700..6_500)
        val content = result.file.readBytes().decodeToString()
        assertEquals("ftyp", content.substring(4, 8))
        assertEquals(format == FileFormat.Mp4, "avc1" in content)
        assertTrue("mp4a" in content)
    }

    @Test
    fun aStreamWithOneListBecomesOneFile() {
        assertWhole(run("/ts/index.m3u8"))
        assertEquals(setOf("/ts/index.m3u8", "/ts/part0.ts", "/ts/part1.ts", "/ts/part2.ts"), requested.toSet())
        assertEquals(100, around.percents.last())
    }

    /** Many sites give the parts only to their own pages. */
    @Test
    fun theListAndEveryPartSayWhereTheStreamWasFound() {
        around.referer = "https://videos.example.org/"
        assertWhole(run("/hls/index.m3u8"))
        assertEquals(setOf("https://videos.example.org/"), server.requests.map { it.headers["Referer"] }.toSet())
    }

    @Test
    fun takesTheBestQualityAndItsSound() {
        assertWhole(run("/hls/index.m3u8"))
        assertTrue(requested.containsAll(listOf("/hls/big2.m4s", "/hls/sound2.m4s")))
        assertFalse(requested.any { "small" in it })
    }

    @Test
    fun takesTheQualityThatWasChosen() {
        around.side = 36
        assertWhole(run("/hls/index.m3u8"))
        assertTrue(requested.containsAll(listOf("/hls/small2.m4s", "/hls/sound2.m4s")))
        assertFalse(requested.any { "big" in it })
    }

    /** Nobody knows why it is gone, but the smallest is closest to what was asked for. */
    @Test
    fun takesTheSmallestWhenTheChosenQualityIsGone() {
        around.side = 20
        assertWhole(run("/hls/index.m3u8"))
        assertFalse(requested.any { "big" in it })
    }

    @Test
    fun aDashStreamBecomesOneFile() {
        assertWhole(run("/dash/index.mpd"))
        assertTrue(requested.containsAll(listOf("/dash/part0-3.m4s", "/dash/part1-3.m4s")))
    }

    @Test
    fun aStreamWithoutAPictureIsASoundFile() = assertWhole(run("/hls/sound.m3u8"), FileFormat.M4a)

    @Test
    fun continuesWithThePartsThatAreMissing() {
        val normal = server.special
        server.special = {
            if (it.url.encodedPath == "/ts/part2.ts") {
                MockResponse.Builder().onRequestStart(SocketEffect.CloseSocket()).build()
            } else {
                normal(it)
            }
        }
        val request = around.request("/ts/index.m3u8")
        assertThrows(IOException::class.java) { runBlocking { streams.run(StreamKind.Hls, request, around) } }
        assertEquals(StreamKind.Hls, streams.begun(around.folder))
        server.special = normal
        server.requests.clear()
        val result = runBlocking { streams.run(StreamKind.Hls, request, around) }
        assertWhole(result)
        assertEquals("Everything else was there", listOf("/ts/part2.ts"), requested)
    }

    @Test
    fun anEncryptedStreamIsRefusedBeforeAnyPartIsFetched() {
        val key = "#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\"\n"
        val sample = "#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"skd://1\",KEYFORMAT=\"com.apple.streamingkeydelivery\"\n"
        val unknown = "#EXT-X-KEY:METHOD=NEW-AES,URI=\"a://b\",KEYFORMAT=\"org.example.unknown\"\n"
        listOf(key, sample, unknown).forEach { line ->
            // Only from the second part on, which is easy to miss.
            changedLists["/ts/index.m3u8"] = { it.replace("#EXTINF:2.000000,\npart1", "$line#EXTINF:2.0,\npart1") }
            assertEquals(ErrorCode.ProtectedStream, fails("/ts/index.m3u8"))
        }
        listOf("#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"a,METHOD=NONE,b\"\n", "\u0001$key").forEach { hidden ->
            changedLists["/ts/index.m3u8"] = { it.replaceFirst("#EXTINF", "$hidden#EXTINF") }
            assertEquals(ErrorCode.ProtectedStream, fails("/ts/index.m3u8"))
        }
        // The list of qualities says nothing about it, and the sound alone is encrypted.
        changedLists["/hls/sound.m3u8"] = { it.replaceFirst("#EXTINF", "$key#EXTINF") }
        assertEquals(ErrorCode.ProtectedStream, fails("/hls/index.m3u8"))
        changedLists["/hls/index.m3u8"] = {
            it.replaceFirst("#EXT-X-MEDIA", key.replace("X-KEY", "X-SESSION-KEY") + "#EXT-X-MEDIA")
        }
        assertEquals(ErrorCode.ProtectedStream, fails("/hls/index.m3u8"))
        val widevine = "<ContentProtection schemeIdUri=\"urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed\"/>"
        val unnamed = "<x:ContentProtection xmlns:x=\"urn:mpeg:dash:schema:mpd:2011\" schemeIdUri=\"urn:other\"/>"
        listOf(widevine, unnamed).forEach { element ->
            changedLists["/dash/index.mpd"] = { it.replaceFirst("<SegmentTemplate", "$element<SegmentTemplate") }
            assertEquals(ErrorCode.ProtectedStream, fails("/dash/index.mpd"))
        }
        assertEquals(
            "Only lists",
            emptyList<String>(),
            requested.filterNot {
                it.endsWith("m3u8") || it.endsWith("mpd")
            }
        )
    }

    @Test
    fun aKeyOfNothingIsNoEncryption() {
        changedLists["/ts/index.m3u8"] = { it.replaceFirst("#EXTINF", "#EXT-X-KEY:METHOD=NONE\n#EXTINF") }
        assertWhole(run("/ts/index.m3u8"))
    }

    @Test
    fun aLiveStreamIsRefused() {
        changedLists["/ts/index.m3u8"] = {
            it.replace("#EXT-X-ENDLIST", "").replace("#EXT-X-PLAYLIST-TYPE:VOD\n", "")
        }
        assertEquals(ErrorCode.LiveStream, fails("/ts/index.m3u8"))
        changedLists["/dash/index.mpd"] = { it.replace("type=\"static\"", "type=\"dynamic\"") }
        assertEquals(ErrorCode.LiveStream, fails("/dash/index.mpd"))
        assertFalse(requested.any { "part" in it })
    }

    /** Media3 reads a list without an end for ever, and nobody could cancel it. */
    @Test(timeout = 20_000)
    fun aListThatWasCutOffIsRefused() {
        changedLists["/dash/index.mpd"] = { it.substringBefore("</Period>") }
        assertEquals(ErrorCode.DamagedFile, fails("/dash/index.mpd"))
        assertFalse(requested.any { "part" in it })
    }

    @Test
    fun partsOnRefusedAddressesAreNotFetched() {
        changedLists["/ts/index.m3u8"] = { it.replace("part1.ts", "http://media.example.net/part1.ts") }
        around.refused = { if ("example.net" in it) ErrorCode.RestrictedPlatform else null }
        assertEquals(ErrorCode.RestrictedPlatform, fails("/ts/index.m3u8"))
        assertFalse(server.requests.any { it.url.host == "media.example.net" })
    }

    @Test
    fun aPageInsteadOfAPartIsFetchedAgain() {
        val normal = server.special
        server.special = {
            if (it.url.encodedPath == "/ts/part1.ts") {
                MockResponse.Builder().body("<html>Sorry</html>").build()
            } else {
                normal(it)
            }
        }
        assertEquals(ErrorCode.ServerProblem, fails("/ts/index.m3u8"))
        server.special = normal
        assertWhole(run("/ts/index.m3u8"))
    }

    @Test
    fun aStreamThatIsShorterThanItSaysIsNoSuccess() {
        changedLists["/ts/index.m3u8"] = { it.replace("#EXTINF:2.000000,\npart2", "#EXTINF:9.0,\npart2") }
        assertEquals(ErrorCode.DamagedFile, fails("/ts/index.m3u8"))
    }

    @Test
    fun missingAndForbiddenPartsAreExpiredLinks() {
        val normal = server.special
        server.special = {
            if (it.url.encodedPath == "/ts/part1.ts") MockResponse.Builder().code(403).build() else normal(it)
        }
        assertEquals(ErrorCode.LinkExpired, fails("/ts/index.m3u8"))
        server.special = {
            if (it.url.encodedPath == "/ts/part1.ts") MockResponse.Builder().code(503).build() else normal(it)
        }
        val problem = assertThrows(WebProblem::class.java) { run("/ts/index.m3u8") }
        assertTrue(problem.canRetry)
    }

    @Test
    fun stopsWhenThePhoneIsFull() {
        around.onBytes = { if (it > 0) around.freeBytes = 0 }
        assertThrows(NotEnoughSpace::class.java) { run("/ts/index.m3u8") }
    }

    @Test
    fun cancellingStopsAtOnce() = runBlocking {
        around.patience = 60.seconds
        val normal = server.special
        val waiting = CompletableDeferred<Unit>()
        server.special = {
            if (it.url.encodedPath == "/ts/part1.ts") {
                waiting.complete(Unit)
                MockResponse.Builder().body("late").headersDelay(20, TimeUnit.SECONDS).build()
            } else {
                normal(it)
            }
        }
        val job = launch(Dispatchers.Default) { load("/ts/index.m3u8") }
        waiting.await()
        val took = measureTime { job.cancelAndJoin() }
        assertTrue("$took", took < 2.seconds)
        assertNotNull(streams.begun(around.folder))
    }

    /** Refuses what it does not know, instead of loading half of it. */
    @Test
    fun plansOnlyWhatItUnderstands() {
        fun plan(kind: StreamKind, text: String) =
            StreamPlanner { StreamList(it, text) }.plan(kind, Uri.parse("http://a/b"))
        assertThrows(IOException::class.java) { plan(StreamKind.Hls, "#EXTM3U\n#EXT-X-ENDLIST\n") }
        val list = resource("/streams/dash/index.mpd")
        val twice = list.replace("</Period>", "</Period><Period id=\"1\" start=\"PT6S\"></Period>")
        assertThrows(IOException::class.java) { plan(StreamKind.Dash, twice) }
        assertNull(plan(StreamKind.Dash, list).keys.find { it.periodIndex != 0 })
    }

    private fun resource(path: String) = javaClass.getResourceAsStream(path)!!.use { it.readBytes().decodeToString() }

    @Test
    fun nothingIsLeftOutsideTheFolder() {
        run("/ts/index.m3u8")
        assertEquals(listOf("job"), temporary.root.list()?.toList())
        assertTrue(File(around.folder, "joined.mp4").exists())
    }
}

/** Robolectric's clock stands still, and Media3 waits a few milliseconds here and there. */
class RunningClock : ExternalResource() {
    private lateinit var thread: Thread

    override fun before() {
        thread = thread(name = "RunningClock") {
            try {
                while (true) {
                    Thread.sleep(TICK)
                    ShadowSystemClock.advanceBy(Duration.ofMillis(TICK))
                }
            } catch (_: InterruptedException) {
                // The test is over.
            }
        }
    }

    override fun after() {
        thread.interrupt()
        thread.join()
    }

    private companion object {
        const val TICK = 5L
    }
}
