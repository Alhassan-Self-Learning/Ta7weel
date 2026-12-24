package com.ta7weel.source.social

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.network.WebClient
import com.ta7weel.core.network.WebProblem
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class YtDlpTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val server = MockWebServer()
    private val web = WebClient(
        guard = { null },
        version = "1",
        lookUp = { listOf(InetAddress.getByName("127.0.0.1")) },
        isAllowed = { true }
    )
    private val own = context.assets.open("downloader/yt-dlp-version").use { it.readBytes().decodeToString() }
    private val answers = mutableMapOf<String, MockResponse>()
    private var says: (File) -> String? = { it.name.removeSuffix(".new") }

    @Before
    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) =
                answers[request.url.encodedPath] ?: MockResponse.Builder().code(404).build()
        }
        server.start()
    }

    @After
    fun close() = server.close()

    private fun ytDlp() = YtDlp(context, web, "http://github.test:${server.port}/releases") { says(it) }

    private fun zip(vararg names: String): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            for (name in names) {
                zip.putNextEntry(ZipEntry(name))
                zip.write("# $name".toByteArray())
            }
        }
        return "#!/usr/bin/env python3\n".toByteArray() + bytes.toByteArray()
    }

    private fun publish(version: String, program: ByteArray, sum: String = YtDlp.sha256(program)) {
        answers["/releases/latest"] =
            MockResponse.Builder().code(302).setHeader("Location", "/releases/tag/$version").build()
        answers["/releases/tag/$version"] = MockResponse.Builder().code(200).build()
        answers["/releases/download/$version/SHA2-256SUMS"] =
            MockResponse.Builder().body("${"0".repeat(64)}  yt-dlp.exe\n$sum  yt-dlp\n").build()
        answers["/releases/download/$version/yt-dlp"] =
            MockResponse.Builder().body(okio.Buffer().write(program)).build()
    }

    private fun installed() = File(context.noBackupFilesDir, "yt-dlp").list().orEmpty().toSet()

    @Test
    fun theVersionOfTheAppIsReadyWithoutTheInternet() = runBlocking {
        val folder = ytDlp().folder()
        assertEquals(own, folder.name)
        assertTrue(File(folder, "yt_dlp/YoutubeDL.py").length() > 0)
        assertTrue(File(folder, "yt_dlp_ejs/yt/solver").isDirectory)
        assertFalse(File(folder, "__main__.py").exists())
        assertTrue(File(folder, "yt_dlp/version.py").readText().contains("'$own'"))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun aNewerOneTakesItsPlace() = runBlocking {
        publish(NEWER, zip("yt_dlp/__init__.py"))
        val ytDlp = ytDlp()
        assertTrue(ytDlp.update())
        assertEquals(NEWER, ytDlp.version())
        // The old one can still be in use, so it only goes with the next start of the app.
        assertEquals(setOf(own, NEWER), installed())
        assertEquals(NEWER, ytDlp().version())
        assertEquals(setOf(NEWER), installed())
        assertFalse(ytDlp().update())
    }

    @Test
    fun theSameOrAnOlderOneIsNotLoaded() = runBlocking {
        for (version in listOf(own, "2020.01.01")) {
            publish(version, zip("yt_dlp/__init__.py"))
            assertFalse(ytDlp().update())
        }
        assertEquals(own, ytDlp().version())
    }

    @Test
    fun oneThatDoesNotStartIsThrownAway() = runBlocking {
        publish(NEWER, zip("yt_dlp/__init__.py"))
        says = { null }
        val ytDlp = ytDlp()
        assertFalse(ytDlp.update())
        assertEquals(own, ytDlp.version())
        assertEquals(setOf(own), installed())
    }

    @Test
    fun oneThatIsNotWhatWasPublishedIsNotUnpacked() {
        publish(NEWER, zip("yt_dlp/__init__.py"), sum = "1".repeat(64))
        val problem = assertThrows(WebProblem::class.java) { runBlocking { ytDlp().update() } }
        assertEquals(ErrorCode.DamagedFile, problem.code)
        assertEquals(setOf(own), installed())
    }

    @Test
    fun aStrangeNameOfAReleaseIsRefused() {
        for (name in listOf("nightly", "2027.01.01-x", "..", "9999")) {
            publish(name, zip("yt_dlp/__init__.py"))
            assertThrows(name, WebProblem::class.java) { runBlocking { ytDlp().update() } }
        }
    }

    @Test
    fun onlyTheTwoFoldersAreUnpacked() {
        val folder = File(context.cacheDir, "unpacked")
        val names = arrayOf(
            "yt_dlp/__init__.py", "yt_dlp/a/b.py", "yt_dlp_ejs/c.js",
            "__main__.py", "yt_dlp/../../out.py", "/yt_dlp/x.py", "yt_dlp/..", "yt_dlp/./y.py", "other/yt_dlp/z.py"
        )
        YtDlp.unpack(zip(*names).inputStream(), folder)
        val found = folder.walk().filter(File::isFile).map { it.relativeTo(folder).path }.toSet()
        assertEquals(setOf("yt_dlp/__init__.py", "yt_dlp/a/b.py", "yt_dlp_ejs/c.js"), found)
        assertFalse(File(context.cacheDir, "out.py").exists())
    }

    @Test
    fun somethingElseIsNoYtDlp() {
        val folder = File(context.cacheDir, "nothing")
        for (content in listOf(ByteArray(0), "#".toByteArray(), "<html>".toByteArray(), zip("other.py"))) {
            assertThrows(IOException::class.java) { YtDlp.unpack(content.inputStream(), folder) }
        }
    }

    @Test
    fun versionsAreInTheOrderOfTheirDays() {
        val order = listOf("2025.9.5", "2025.12.08", "2026.01.02", "2026.01.02.1", "2026.01.02.123456")
        assertEquals(order, order.shuffled().sortedBy { YtDlpVersion.parse(it) })
        for (text in listOf("", "2026", "2026.1", "v2026.1.1", "2026.01.01 ", "2026.01.01.1.1")) {
            assertNull(text, YtDlpVersion.parse(text))
        }
    }

    private companion object {
        const val NEWER = "2099.01.02"
    }
}
