package com.ta7weel.core.network

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.model.ErrorCode
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WebClientTest {
    private val server = MockWebServer()
    private val local = InetAddress.getByName("127.0.0.1")
    private val names = mutableMapOf(
        "files.example.org" to local,
        "home.example.org" to InetAddress.getByName("192.168.1.1")
    )
    private val guarded = mutableListOf<String>()

    private val client = WebClient(
        guard = {
            guarded += it
            ErrorCode.RestrictedPlatform.takeIf { _ -> "youtube.com" in it }
        },
        version = "1.2",
        lookUp = { name -> listOf(names[name] ?: throw UnknownHostException(name)) },
        // The address of the test server stands for the internet.
        isAllowed = { it == local || PublicAddress.isPublic(it) },
        patience = 500.milliseconds
    )

    @Before
    fun start() = server.start()

    @After
    fun close() = server.close()

    private fun address(path: String, host: String = "files.example.org") = "http://$host:${server.port}$path"

    private fun answer(status: Int = 200, body: String = "", vararg headers: Pair<String, String>) = server.enqueue(
        MockResponse.Builder().code(status).body(body)
            .apply { headers.forEach { (name, value) -> addHeader(name, value) } }.build()
    )

    private fun read(address: String, allowHttp: Boolean = true) = runBlocking {
        client.open(Request.Builder().url(address).build(), allowHttp) {
            it.request.url.encodedPath to it.body.string()
        }
    }

    private fun problem(address: String, allowHttp: Boolean = true): WebProblem =
        assertThrows(WebProblem::class.java) { read(address, allowHttp) }

    @Test
    fun saysWhoItIsAndNothingAboutTheUser() {
        answer(302, "", "Location" to "/file", "Set-Cookie" to "id=1")
        answer(body = "here")
        assertEquals("/file" to "here", read(address("/start")))
        repeat(2) {
            val sent = server.takeRequest().headers
            assertEquals("Ta7weel/1.2 (Android)", sent["User-Agent"])
            assertNull(sent["Cookie"])
            assertNull(sent["Referer"])
        }
    }

    @Test
    fun everyRedirectIsCheckedBeforeItIsFollowed() {
        answer(301, "", "Location" to "/second")
        answer(307, "", "Location" to "https://www.youtube.com/watch?v=1")
        val refused = problem(address("/first"))
        assertEquals(ErrorCode.RestrictedPlatform, refused.code)
        assertEquals("https://www.youtube.com/watch?v=1", refused.address)
        assertEquals(2, server.requestCount)
        assertEquals(listOf(address("/first"), address("/second"), "https://www.youtube.com/watch?v=1"), guarded)
    }

    @Test
    fun aNameThatLeadsIntoTheHomeNetworkIsRefused() {
        assertEquals(ErrorCode.PrivateAddress, problem(address("/", host = "home.example.org")).code)
        answer(302, "", "Location" to address("/", host = "home.example.org"))
        assertEquals(ErrorCode.PrivateAddress, problem(address("/")).code)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun aNumberInTheHomeNetworkIsRefused() {
        listOf(
            "http://10.0.0.1/",
            "http://192.168.1.1/",
            "http://[::1]/",
            "http://[fe80::1]/",
            "http://169.254.169.254/latest"
        )
            .forEach { target ->
                answer(302, "", "Location" to target)
                assertEquals(target, ErrorCode.PrivateAddress, problem(address("/")).code)
            }
    }

    @Test
    fun endlessRedirectsEnd() {
        repeat(30) { answer(302, "", "Location" to "/again") }
        assertEquals(ErrorCode.LinkExpired, problem(address("/")).code)
        assertEquals(11, server.requestCount)
    }

    @Test
    fun aRedirectIntoAnAppIsNotFollowed() {
        answer(302, "", "Location" to "intent://open#Intent;package=org.example;end")
        assertEquals(ErrorCode.LinkExpired, problem(address("/")).code)
    }

    @Test
    fun withoutPermissionNothingIsSentUnencrypted() {
        assertEquals(ErrorCode.InsecureLink, problem(address("/"), allowHttp = false).code)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun aSilentServerCanBeTriedAgain() {
        server.enqueue(MockResponse.Builder().headersDelay(5, TimeUnit.SECONDS).build())
        val silent = problem(address("/"))
        assertEquals(ErrorCode.ServerProblem to true, silent.code to silent.canRetry)
        val unknown = problem("http://nowhere.example.org/")
        assertEquals(ErrorCode.ServerProblem to true, unknown.code to unknown.canRetry)
    }

    @Test
    fun cancellingEndsTheConnectionAtOnce() = runBlocking {
        val patient = WebClient({ null }, "1", { listOf(local) }, { true }, patience = 60.seconds)
        server.enqueue(MockResponse.Builder().headersDelay(30, TimeUnit.SECONDS).build())
        val job = launch(Dispatchers.Default) {
            patient.open(Request.Builder().url(address("/")).build(), allowHttp = true) {}
        }
        server.takeRequest()
        val took = measureTime { job.cancelAndJoin() }
        assertTrue("$took", took < 1.seconds)
    }

    @Test
    fun aProxyDoesNotOpenAWayIntoTheHomeNetwork() {
        val before = ProxySelector.getDefault()
        ProxySelector.setDefault(object : ProxySelector() {
            override fun select(uri: URI) =
                listOf(Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved("localhost", server.port)))

            override fun connectFailed(uri: URI, address: SocketAddress, failure: IOException) = Unit
        })
        try {
            answer(body = "through the proxy")
            assertEquals("through the proxy", read("http://only-the-proxy-knows.example/").second)
            assertEquals(ErrorCode.PrivateAddress, problem("http://home.example.org/").code)
            assertEquals(1, server.requestCount)
        } finally {
            ProxySelector.setDefault(before)
        }
    }
}
