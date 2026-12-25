package com.ta7weel.source.direct

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.network.WebClient
import com.ta7weel.core.network.WebProblem
import com.ta7weel.source.api.Link
import com.ta7weel.source.api.LinkClassifier
import com.ta7weel.source.api.LinkGuard
import com.ta7weel.source.api.RemoteItem
import com.ta7weel.source.api.Resolution
import java.net.InetAddress
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DirectResolverTest {
    private val server = MockWebServer()
    private val classifier = LinkClassifier.load(ApplicationProvider.getApplicationContext<Context>())
    private val web = WebClient(
        LinkGuard { classifier },
        "1",
        lookUp = { listOf(InetAddress.getByName("127.0.0.1")) },
        isAllowed = { true }
    )
    private val resolver = DirectResolver(web) { classifier }
    private var answer: (RecordedRequest) -> MockResponse = { MockResponse() }

    @Before
    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = answer(request)
        }
        server.start()
    }

    @After
    fun close() = server.close()

    private fun link(path: String) = checkNotNull(Link.parse("http://files.example.org:${server.port}$path"))

    private fun resolve(path: String) = runBlocking { resolver.resolve(link(path), allowHttp = true) }

    private fun item(path: String): RemoteItem = (resolve(path) as Resolution.Items).items.single()

    private fun response(status: Int, vararg headers: Pair<String, String>) = MockResponse.Builder().code(status)
        .apply { headers.forEach { (name, value) -> setHeader(name, value) } }.build()

    @Test
    fun theHeadersAreEnough() {
        answer = { response(200, "Content-Length" to "5000", "Content-Type" to "Video/MP4; codecs=avc1") }
        val item = item("/films/a%20film.mp4?key=1")
        assertEquals(listOf("a film.mp4", 5000L, "video/mp4"), listOf(item.name, item.size, item.mimeType))
        assertEquals("HEAD", server.takeRequest().method)
        assertEquals(1, server.requestCount)
    }

    /** Some servers send the file although only its headers were asked for. It must not get into the next answer. */
    @Test
    fun aFileThatComesWithTheHeadersDoesNoHarm() = runBlocking {
        answer = { MockResponse.Builder().body("a".repeat(50_000)).build() }
        assertEquals(50_000L, item("/a.txt").size)
        val request = Request.Builder().url(link("/a.txt").address).build()
        assertEquals("a".repeat(50_000), web.open(request, allowHttp = true) { it.body.string() })
    }

    @Test
    fun asksForOneByteWhenTheServerDoesNotKnowTheQuestion() {
        answer = {
            if (it.method ==
                "HEAD"
            ) {
                response(405)
            } else {
                response(
                    206,
                    "Content-Range" to "bytes 0-0/7000",
                    "Content-Type" to "audio/mpeg"
                )
            }
        }
        assertEquals(7000L, item("/a.mp3").size)
        server.takeRequest()
        assertEquals("bytes=0-0", server.takeRequest().headers["Range"])
    }

    @Test
    fun theNameComesFromTheBestPlace() {
        answer = { response(200, "Content-Disposition" to "attachment; filename=\"Report 1.pdf\"") }
        assertEquals("Report 1.pdf", item("/get").name)
        answer = { if (it.url.encodedPath == "/get") response(302, "Location" to "/files/song.mp3") else response(200) }
        assertEquals("song.mp3", item("/get").name)
        answer = { if (it.url.encodedPath == "/song.mp3") response(302, "Location" to "/0f3a") else response(200) }
        assertEquals("song.mp3", item("/song.mp3").name)
        answer = { response(200) }
        assertEquals(null, item("/").name)
    }

    @Test
    fun aRedirectToARestrictedPlatformBecomesAHandOff() {
        answer = { response(302, "Location" to "https://fb.watch/abc") }
        assertEquals("facebook", (resolve("/short") as Resolution.NeedsHandOff).platform.id)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun aRedirectToAPostIsNoFile() {
        answer = {
            if (it.url.encodedPath != "/short") {
                response(200, "Content-Type" to "video/mp4")
            } else {
                response(302, "Location" to "http://youtu.be:${server.port}/jNQXAC9IVRw")
            }
        }
        assertEquals("youtube", (resolve("/short") as Resolution.NeedsHandOff).platform.id)
    }

    @Test
    fun aRedirectIntoAPrivateNetworkIsRefused() {
        listOf("http://192.168.1.1/", "http://localhost/", "http://router.lan/a.mp4").forEach { target ->
            answer = { response(302, "Location" to target) }
            val problem = assertThrows(WebProblem::class.java) { resolve("/a.mp4") }
            assertEquals(target, ErrorCode.PrivateAddress, problem.code)
        }
    }

    @Test
    fun appsAreRefusedByNameAndByType() {
        answer = { response(200) }
        assertEquals(Resolution.Unsupported(ErrorCode.UnsafeFile), resolve("/game.apk"))
        answer = { response(200, "Content-Type" to "application/vnd.android.package-archive") }
        assertEquals(Resolution.Unsupported(ErrorCode.UnsafeFile), resolve("/download"))
    }

    @Test
    fun saysWhyThereIsNoFile() {
        mapOf(
            401 to ErrorCode.SignInNeeded,
            403 to ErrorCode.LinkExpired,
            404 to ErrorCode.LinkExpired
        ).forEach { (status, code) ->
            answer = { response(status) }
            assertEquals(code, assertThrows(WebProblem::class.java) { resolve("/a.mp4") }.code)
        }
    }

    @Test
    fun onlyTakesDirectLinks() {
        fun matches(address: String) = resolver.matches(checkNotNull(Link.parse(address)))
        assertTrue(matches("https://example.org/a.mp4"))
        assertFalse(matches("https://bsky.app/profile/a/post/b"))
        assertFalse(matches("https://www.youtube.com/watch?v=1"))
        assertFalse(matches("http://192.168.1.1/a.mp4"))
    }
}
