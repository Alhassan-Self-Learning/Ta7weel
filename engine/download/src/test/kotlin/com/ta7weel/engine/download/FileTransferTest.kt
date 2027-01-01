package com.ta7weel.engine.download

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.files.NotEnoughSpace
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.network.WebProblem
import com.ta7weel.engine.download.FileServer.Companion.checksum
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FileTransferTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val server = FileServer()
    private lateinit var around: Around

    @Before
    fun start() {
        server.start()
        around = Around(temporary.root, server)
    }

    @After
    fun close() = server.server.close()

    private fun run(path: String = "/film.mp4", name: String = path.substringAfterLast('/')): Downloaded = runBlocking {
        FileTransfer(around.web).run(around.request(path, name), around, around)
    }

    private fun file(path: String = "/film.mp4") = run(path) as Downloaded.AFile

    private fun fails(path: String = "/film.mp4", name: String = path.substringAfterLast('/')): ErrorCode =
        when (val problem = assertThrows(IOException::class.java) { run(path, name) }) {
            is WebProblem -> problem.code
            is FileProblem -> problem.code
            else -> throw problem
        }

    /** Leaves the first part of the file behind, the way a broken connection does. */
    private fun breakOff(after: Int = 100_000) {
        server.breaksAfter = after
        assertEquals(ErrorCode.ServerProblem, fails())
        server.breaksAfter = null
        assertTrue("${around.part.length()}", around.part.length() in 1..after.toLong())
        assertTrue(FileTransfer(around.web).hasBegun(around.folder))
        around.found = null
    }

    private fun assertComplete(result: Downloaded.AFile) =
        assertEquals(checksum(server.content), checksum(result.file.readBytes()))

    private fun answer(status: Int = 200, body: String = "", vararg headers: Pair<String, String>) {
        server.special = {
            MockResponse.Builder().code(status).body(body)
                .apply { headers.forEach { (name, value) -> setHeader(name, value) } }.build()
        }
    }

    @Test
    fun downloadsAFileOverOneConnection() {
        val result = file()
        assertComplete(result)
        assertEquals(FileFormat.Mp4, result.format)
        assertEquals(300_000L to FileFormat.Mp4, around.found)
        assertEquals(300_000L to 300_000L, around.progress.last())
        assertEquals(1, server.requests.size)
        assertEquals("identity", server.requests.single().headers["Accept-Encoding"])
    }

    @Test
    fun saysWhereAFileWasFoundAlsoWhenItContinues() {
        around.referer = "https://videos.example.org/"
        breakOff()
        assertComplete(file())
        assertEquals(List(2) { around.referer }, server.requests.map { it.headers["Referer"] })
    }

    @Test
    fun saysNothingAboutWhereAPastedLinkIsFrom() {
        file()
        assertNull(server.requests.single().headers["Referer"])
    }

    // Resume

    @Test
    fun continuesAfterABrokenConnection() {
        breakOff()
        val had = around.part.length()
        assertComplete(file())
        val second = server.requests.last().headers
        assertEquals("bytes=$had-" to "\"one\"", second["Range"] to second["If-Range"])
        assertEquals(0, around.changes)
    }

    @Test
    fun continuesAgainAndAgain() {
        server.breaksAfter = 40_000
        repeat(6) { fails() }
        server.breaksAfter = null
        assertComplete(file())
        assertEquals(8, server.requests.size + 1)
    }

    @Test
    fun aDateIsEnoughToContinue() {
        server.eTag = null
        breakOff()
        assertComplete(file())
        assertEquals(server.lastModified, server.requests.last().headers["If-Range"])
    }

    /** A weak tag only promises that two files look alike. */
    @Test
    fun aWeakTagIsNoProof() {
        server.eTag = "W/\"one\""
        breakOff()
        assertComplete(file())
        assertEquals(server.lastModified, server.requests.last().headers["If-Range"])
    }

    @Test
    fun withoutProofItStartsAgain() {
        server.eTag = null
        server.lastModified = null
        breakOff()
        assertComplete(file())
        assertNull(server.requests.last().headers["Range"])
    }

    @Test
    fun aFileThatChangedStartsAgainAndSaysSo() {
        breakOff()
        server.content = FileServer.video(size = 250_000, seed = 2)
        server.eTag = "\"two\""
        server.lastModified = "Thu, 22 Oct 2015 07:28:00 GMT"
        assertComplete(file())
        assertEquals(1, around.changes)
        assertEquals(250_000L, around.found?.first)
    }

    /** The end of the new file behind the start of the old one would look complete. */
    @Test
    fun aServerThatIgnoresTheConditionDoesNotMixTwoFiles() {
        breakOff()
        server.ignoresCondition = true
        server.content = FileServer.video(size = 300_000, seed = 2)
        server.eTag = "\"two\""
        assertComplete(file())
        assertEquals(1, around.changes)
    }

    @Test
    fun aServerThatCannotSendPartsSendsEverythingAgain() {
        breakOff()
        server.sendsParts = false
        assertComplete(file())
        assertEquals("It is the same file", 0, around.changes)
    }

    @Test
    fun aCompleteFileIsNotLoadedTwice() {
        file()
        val before = around.part.readBytes()
        assertComplete(file())
        assertEquals(checksum(before), checksum(around.part.readBytes()))
        assertEquals(416, server.requests.size.let { if (it == 2) 416 else 0 })
    }

    @Test
    fun continuesAtTheMirrorAndGoesBackToTheLinkWhenThatHasExpired() {
        server.special = {
            when (it.url.encodedPath) {
                "/film.mp4" -> MockResponse.Builder().code(302).setHeader("Location", "/mirror-1/film.mp4").build()
                else -> null
            }
        }
        breakOff()
        server.breaksAfter = 50_000
        fails()
        assertEquals("/mirror-1/film.mp4", server.requests.last().url.encodedPath)
        assertEquals(3, server.requests.size)
        server.breaksAfter = null
        server.special = {
            when (it.url.encodedPath) {
                "/film.mp4" -> MockResponse.Builder().code(302).setHeader("Location", "/mirror-2/film.mp4").build()
                "/mirror-1/film.mp4" -> MockResponse.Builder().code(403).build()
                else -> null
            }
        }
        assertComplete(file())
        assertEquals("/mirror-2/film.mp4", server.requests.last().url.encodedPath)
        assertEquals(0, around.changes)
    }

    /** The Wi-Fi of a hotel answers for every site until the user has signed in there. */
    @Test
    fun aPageInTheMiddleOfADownloadCostsNothing() {
        breakOff()
        val had = around.part.length()
        answer(200, "<html><form><input type=password></form></html>", "Content-Type" to "text/html")
        val page = assertThrows(WebProblem::class.java) { run() }
        assertEquals(ErrorCode.SignInNeeded to true, page.code to page.canRetry)
        around.refused = { ErrorCode.PrivateAddress }
        val refused = assertThrows(WebProblem::class.java) { run() }
        assertEquals(ErrorCode.PrivateAddress to true, refused.code to refused.canRetry)
        around.refused = { null }
        server.special = { null }
        assertEquals(had, around.part.length())
        assertComplete(file())
    }

    // What the server says

    @Test
    fun anExpiredLinkIsNotTriedAgain() {
        listOf(403, 404, 410).forEach { status ->
            answer(status)
            val problem = assertThrows(WebProblem::class.java) { run() }
            assertEquals(ErrorCode.LinkExpired to false, problem.code to problem.canRetry)
        }
        breakOffAndExpire()
    }

    private fun breakOffAndExpire() {
        server.special = { null }
        breakOff()
        answer(403)
        assertEquals(ErrorCode.LinkExpired, fails())
    }

    @Test
    fun aBusyServerIsLeftAloneForAsLongAsItWants() {
        answer(503, "", "Retry-After" to "90")
        val problem = assertThrows(WebProblem::class.java) { run() }
        assertEquals(true to 90.seconds, problem.canRetry to problem.retryAfter)
    }

    @Test
    fun signInPagesAreRecognised() {
        answer(401)
        assertEquals(ErrorCode.SignInNeeded, fails())
        val form = "<!DOCTYPE html><html>${"<!-- long -->".repeat(2_000)}<input name=p type='password'></html>"
        answer(200, form, "Content-Type" to "text/html")
        assertEquals(ErrorCode.SignInNeeded, fails())
        server.special = {
            if (it.url.encodedPath == "/film.mp4") {
                MockResponse.Builder().code(302).setHeader("Location", "/accounts/login?next=/film.mp4").build()
            } else {
                MockResponse.Builder().body("<html><script src=a.js></script></html>").build()
            }
        }
        assertEquals(ErrorCode.SignInNeeded, fails())
        assertFalse(around.part.exists())
    }

    @Test
    fun aPageInsteadOfAFileIsAnError() {
        answer(200, "<!doctype html><title>Our films</title>", "Content-Type" to "video/mp4")
        assertEquals(ErrorCode.NotAFile, fails())
        answer(200, "{\"error\": \"no such film\"}", "Content-Type" to "application/json")
        assertEquals(ErrorCode.NotAFile, fails())
        assertFalse(around.part.exists())
    }

    @Test
    fun aPageThatIsMeantToBeSavedIsAFile() {
        answer(200, "<!doctype html><title>Report</title>", "Content-Disposition" to "attachment; filename=report.html")
        assertEquals(FileFormat.Html, file("/report.html").format)
    }

    @Test
    fun theContentDecidesAndNotTheName() {
        server.type = "image/png"
        assertEquals(FileFormat.Mp4, file("/picture.png").format)
    }

    @Test
    fun programsAreRefusedBeforeTheyAreLoaded() {
        assertEquals(ErrorCode.UnsafeFile, fails("/film.apk"))
        listOf(
            byteArrayOf(0x7F, 0x45, 0x4C, 0x46) + ByteArray(100),
            "MZ".encodeToByteArray() + ByteArray(100),
            "#!/bin/sh\necho".encodeToByteArray()
        ).forEach {
            server.content = it
            assertEquals(ErrorCode.UnsafeFile, fails())
        }
        assertFalse(around.part.exists())
    }

    @Test
    fun anAppWithADifferentNameIsFoundInTheEnd() {
        server.content = archive("AndroidManifest.xml", "classes.dex")
        assertEquals(ErrorCode.UnsafeFile, fails("/get", name = "get"))
        assertEquals(ErrorCode.UnsafeFile, fails("/report.docx"))
        server.content = archive("a.txt")
        assertEquals(ErrorCode.UnsupportedFormat, fails("/report.docx"))
        assertEquals("Not loaded at all", ErrorCode.UnsupportedFormat, fails("/film.mp4"))
        server.content = archive("[Content_Types].xml", "word/document.xml")
        assertEquals(FileFormat.Docx, file("/get").format)
    }

    private fun archive(vararg names: String): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            names.forEach {
                zip.putNextEntry(ZipEntry(it))
                zip.write(1)
            }
        }
        return bytes.toByteArray()
    }

    @Test
    fun anEmptyFileIsAnError() {
        server.content = ByteArray(0)
        assertEquals(ErrorCode.DamagedFile, fails())
    }

    @Test
    fun aServerThatDoesNotKnowTheLength() {
        server.special = {
            MockResponse.Builder().chunkedBody(Buffer().write(server.content), 10_000)
                .setHeader("ETag", "\"one\"").build()
        }
        assertComplete(file())
        assertEquals(300_000L to null, around.progress.last())
        assertNull(around.found?.first)
    }

    @Test
    fun aSlowServerIsFineAndASilentOneIsNot() {
        around.patience = 700.milliseconds
        server.content = FileServer.video(size = 20_000)
        server.special = {
            MockResponse.Builder().body(Buffer().write(server.content))
                .throttleBody(4_000, 300, TimeUnit.MILLISECONDS).build()
        }
        val took = measureTime { assertComplete(file()) }
        assertTrue("$took is longer than the patience", took > 1.seconds)
        server.special = {
            MockResponse.Builder().body(Buffer().write(server.content))
                .throttleBody(10_000, 20, TimeUnit.SECONDS).build()
        }
        val problem = assertThrows(WebProblem::class.java) { run() }
        assertEquals(ErrorCode.ServerProblem to true, problem.code to problem.canRetry)
    }

    @Test
    fun listsOfStreamsAreRecognised() {
        answer(200, "#EXTM3U\n#EXT-X-VERSION:3\n")
        assertEquals(Downloaded.AStream(StreamKind.Hls), run("/film"))
        answer(200, "<?xml version=\"1.0\"?>\n<MPD xmlns=\"urn:mpeg:dash:schema:mpd:2011\"/>")
        assertEquals(Downloaded.AStream(StreamKind.Dash), run("/film"))
        // A list of songs is only a text.
        answer(200, "#EXTM3U\nhttp://example.org/a.mp3\n")
        assertEquals(FileFormat.Txt, (run("/songs", "songs") as Downloaded.AFile).format)
    }

    // The phone

    @Test
    fun checksTheSpaceBeforeItStarts() {
        around.freeBytes = 599_999
        val problem = assertThrows(NotEnoughSpace::class.java) { run() }
        assertEquals("The file and its copy", 600_000L, problem.neededBytes)
        assertFalse(around.part.exists())
        around.freeBytes = 600_000
        assertComplete(file())
    }

    @Test
    fun checksTheSpaceWhileItRuns() {
        server.special = {
            MockResponse.Builder().chunkedBody(Buffer().write(FileServer.video(size = 9_000_000)), 100_000).build()
        }
        around.onBytes = { if (it > 1_000_000) around.freeBytes = 0 }
        assertEquals(ErrorCode.NotEnoughSpace, fails())
        assertTrue("${around.part.length()}", around.part.length() < 5_000_000)
    }

    @Test
    fun cancellingStopsAtOnceAndKeepsWhatIsThere() = runBlocking {
        around.patience = 60.seconds
        server.special = {
            MockResponse.Builder().body(Buffer().write(server.content)).setHeader("ETag", "\"one\"")
                .throttleBody(100_000, 30, TimeUnit.SECONDS).build()
        }
        val begun = CompletableDeferred<Unit>()
        around.onBytes = { if (it > 50_000) begun.complete(Unit) }
        val job =
            launch(Dispatchers.Default) { FileTransfer(around.web).run(around.request("/film.mp4"), around, around) }
        begun.await()
        assertTrue(measureTime { job.cancelAndJoin() } < 1.seconds)
        assertTrue(job.isCancelled)
        server.special = { null }
        val result = FileTransfer(around.web).run(around.request("/film.mp4"), around, around) as Downloaded.AFile
        assertComplete(result)
        assertTrue(server.requests.last().headers["Range"].orEmpty().startsWith("bytes="))
    }
}
