package com.ta7weel.core.network

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.model.ErrorCode
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketAddress
import java.net.URI
import java.util.Base64
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The door for other programs. A small server stands for every site, and says everything back in capitals. */
@RunWith(AndroidJUnit4::class)
class WebTunnelTest {
    private val local = InetAddress.getByName("127.0.0.1")
    private val site = ServerSocket(0, 50, local)
    private val asked = CopyOnWriteArrayList<String>()
    private val ways = CopyOnWriteArrayList<WebTunnel.Way>()

    /** The computer that runs the tests can have a proxy of its own. */
    private val usualProxies = ProxySelector.getDefault()

    init {
        ProxySelector.setDefault(null)
        thread(isDaemon = true) {
            try {
                while (true) {
                    val visitor = site.accept()
                    thread(isDaemon = true) { visitor.use(::shout) }
                }
            } catch (_: IOException) {
                // The test is over.
            }
        }
    }

    private fun shout(visitor: Socket) {
        val text = visitor.getInputStream().bufferedReader()
        while (true) {
            val line = text.readLine() ?: break
            visitor.getOutputStream().write("${line.uppercase()}\n".toByteArray())
        }
    }

    private val tunnel = WebTunnel { host, port, way ->
        asked += "$host:$port"
        ways += way
        when (host) {
            "youtube.com" -> throw WebProblem(ErrorCode.RestrictedPlatform, "No")
            "silent.example.org" -> throw WebProblem(ErrorCode.ServerProblem, "No answer", canRetry = true)
            else -> Socket(local, site.localPort)
        }
    }

    @After
    fun close() {
        ProxySelector.setDefault(usualProxies)
        tunnel.close()
        site.close()
    }

    /** What the door says to [request], and the connection, which goes on behind it. */
    private fun knock(door: WebTunnel, request: String, password: String? = URI(door.address).userInfo): Visit {
        val socket = Socket(local, URI(door.address).port)
        socket.soTimeout = 5_000
        val proof = password?.let {
            "Proxy-Authorization: Basic ${Base64.getEncoder().encodeToString(it.toByteArray())}\r\n"
        }
        socket.getOutputStream().write("$request\r\n${proof.orEmpty()}\r\n".toByteArray())
        return Visit(socket, WebTunnel.readHead(socket.getInputStream()).first())
    }

    private class Visit(val socket: Socket, val answer: String) {
        fun say(line: String): String? {
            socket.getOutputStream().write("$line\n".toByteArray())
            return socket.getInputStream().bufferedReader().readLine()
        }
    }

    @Test
    fun whatIsSaidComesBackFromTheSite() {
        val visit = knock(tunnel, "CONNECT Files.Example.org:443 HTTP/1.1")
        assertEquals("HTTP/1.1 200 Connection established", visit.answer)
        assertEquals("HELLO", visit.say("hello"))
        assertEquals(listOf("files.example.org:443"), asked)
    }

    @Test
    fun theEndOfOneSideReachesTheOther() {
        val visit = knock(tunnel, "CONNECT files.example.org:443 HTTP/1.1")
        visit.socket.shutdownOutput()
        assertEquals(-1, visit.socket.getInputStream().read())
    }

    @Test
    fun anotherAppDoesNotGetIn() {
        for (password in listOf(null, "ta7weel:", "ta7weel:guessed", "")) {
            val answer = knock(tunnel, "CONNECT files.example.org:443 HTTP/1.1", password).answer
            assertEquals("HTTP/1.1 407 Proxy Authentication Required", answer)
        }
        assertTrue(asked.isEmpty())
    }

    @Test
    fun everyDoorHasItsOwnPassword() = WebTunnel { _, _, _ -> throw IOException() }.use {
        assertNotEquals(URI(tunnel.address).userInfo, URI(it.address).userInfo)
    }

    @Test
    fun theProgramChoosesWhichAddressTheSiteSees() {
        for (address in listOf(tunnel.address, tunnel.addressOfIpv6)) {
            assertEquals("HELLO", knock(tunnel, "CONNECT a.org:443 HTTP/1.1", URI(address).userInfo).say("hello"))
        }
        assertEquals(listOf(WebTunnel.Way.Usual, WebTunnel.Way.OnlyIpv6), ways)
    }

    @Test
    fun onlyIpv6NeverFallsBackToTheOtherAddress() {
        val (old, new) = listOf("192.0.2.1", "2001:db8::1").map(InetAddress::getByName)
        assertEquals(listOf(old, new), WebClient.placesFor(WebTunnel.Way.Usual, listOf(new, old)))
        assertEquals(listOf(new), WebClient.placesFor(WebTunnel.Way.Usual, listOf(new)))
        assertEquals(listOf(new), WebClient.placesFor(WebTunnel.Way.OnlyIpv6, listOf(old, new)))
        assertEquals(emptyList<InetAddress>(), WebClient.placesFor(WebTunnel.Way.OnlyIpv6, listOf(old)))
    }

    @Test
    fun ipv6HasTheSameRulesAndIsOnlyWaitedForOnce() {
        val looked = CopyOnWriteArrayList<String>()
        val client = WebClient(
            guard = { url -> ErrorCode.RestrictedPlatform.takeIf { "facebook.com" in url } },
            version = "1",
            lookUp = {
                looked += it
                listOf(InetAddress.getByName(if (it.startsWith("home")) "fd00::1" else "8.8.8.8"))
            }
        )
        client.tunnel().use { door ->
            val password = URI(door.addressOfIpv6).userInfo
            fun answer(host: String) = knock(door, "CONNECT $host:443 HTTP/1.1", password).answer
            assertEquals("HTTP/1.1 403 Forbidden", answer("www.facebook.com"))
            assertEquals("HTTP/1.1 403 Forbidden", answer("home.example.org"))
            // This one has no address of the newer kind, so nothing connects to it.
            assertEquals("HTTP/1.1 502 Bad Gateway", answer("files.example.org"))
            assertEquals("HTTP/1.1 502 Bad Gateway", answer("other.example.org"))
        }
        assertEquals(listOf("home.example.org", "files.example.org"), looked)
    }

    /** A client whose sites are all this test, and whose connections fail when [fails] says so. */
    private fun clientOf(vararg addresses: String, fails: (InetAddress) -> Boolean): WebClient = WebClient(
        guard = { null },
        version = "1",
        lookUp = { addresses.map(InetAddress::getByName) },
        dial = { place, _ ->
            asked += checkNotNull(place.address.hostAddress)
            if (fails(place.address)) throw IOException("No answer")
            Socket(local, site.localPort)
        }
    )

    @Test
    fun aServerThatIsDownIsReplacedByTheNextOne() {
        clientOf("8.8.8.8", "8.8.4.4", "9.9.9.9") { it.hostAddress == "8.8.8.8" }.tunnel().use { door ->
            val visit = knock(door, "CONNECT files.example.org:443 HTTP/1.1")
            assertEquals("HTTP/1.1 200 Connection established", visit.answer)
            visit.socket.close()
        }
        assertEquals(listOf("8.8.8.8", "8.8.4.4"), asked)
    }

    /** The Wi-Fi was away for a second. YouTube would refuse the older address for the rest of the download. */
    @Test
    fun oneBadMomentDoesNotEndIpv6() {
        var isAway = false
        clientOf("2001:4860:4860::8888") { isAway }.tunnel().use { door ->
            val password = URI(door.addressOfIpv6).userInfo
            fun answer() = knock(door, "CONNECT files.example.org:443 HTTP/1.1", password).run {
                socket.close()
                answer
            }
            assertEquals("HTTP/1.1 200 Connection established", answer())
            isAway = true
            assertEquals("HTTP/1.1 502 Bad Gateway", answer())
            isAway = false
            assertEquals("HTTP/1.1 200 Connection established", answer())
        }
    }

    @Test
    fun onlyEncryptedConnectionsAreAskedFor() {
        val refused = listOf(
            "CONNECT files.example.org:80 HTTP/1.1",
            "CONNECT files.example.org HTTP/1.1",
            "CONNECT [::1]:443 HTTP/1.1",
            "GET http://files.example.org/ HTTP/1.1",
            "nonsense"
        )
        for (request in refused) assertEquals(request, "HTTP/1.1 403 Forbidden", knock(tunnel, request).answer)
        assertTrue(asked.isEmpty())
    }

    @Test
    fun aRefusedSiteIsNotTheSameAsASilentOne() {
        assertEquals("HTTP/1.1 403 Forbidden", knock(tunnel, "CONNECT youtube.com:443 HTTP/1.1").answer)
        assertEquals("HTTP/1.1 502 Bad Gateway", knock(tunnel, "CONNECT silent.example.org:443 HTTP/1.1").answer)
    }

    @Test
    fun closingEndsWhatIsStillOpen() {
        val visit = knock(tunnel, "CONNECT files.example.org:443 HTTP/1.1")
        tunnel.close()
        val end = try {
            visit.socket.getInputStream().read()
        } catch (_: IOException) {
            -1
        }
        assertEquals(-1, end)
        // Who comes now is not let in, if the door is found at all.
        assertThrows(IOException::class.java) { knock(tunnel, "CONNECT files.example.org:443 HTTP/1.1") }
        assertEquals(1, asked.size)
    }

    @Test
    fun theDoorOfTheClientHasItsRules() {
        val client = WebClient(
            guard = { url -> ErrorCode.RestrictedPlatform.takeIf { "facebook.com" in url } },
            version = "1",
            lookUp = { listOf(InetAddress.getByName(if (it.startsWith("home")) "192.168.1.1" else "127.0.0.1")) }
        )
        client.tunnel().use { door ->
            for (host in listOf("www.facebook.com", "home.example.org", "files.example.org", "127.0.0.1")) {
                assertEquals(host, "HTTP/1.1 403 Forbidden", knock(door, "CONNECT $host:443 HTTP/1.1").answer)
            }
        }
    }

    @Test
    fun aProxyOfThePhoneIsUsed() {
        val proxy = ServerSocket(0, 50, local)
        val request = CompletableFuture<String>()
        thread(isDaemon = true) {
            proxy.accept().use {
                request.complete(WebTunnel.readHead(it.getInputStream()).first())
                it.getOutputStream().write("HTTP/1.1 200 OK\r\n\r\n".toByteArray())
                shout(it)
            }
        }
        val before = ProxySelector.getDefault()
        ProxySelector.setDefault(Always(proxy.localPort))
        try {
            visitThrough(WebClient(guard = { null }, version = "1"), request)
        } finally {
            ProxySelector.setDefault(before)
            proxy.close()
        }
    }

    private fun visitThrough(client: WebClient, request: CompletableFuture<String>) {
        client.tunnel().use { door ->
            val visit = knock(door, "CONNECT files.example.org:443 HTTP/1.1")
            assertEquals("HTTP/1.1 200 Connection established", visit.answer)
            assertEquals("CONNECT files.example.org:443 HTTP/1.1", request.get(5, TimeUnit.SECONDS))
            assertEquals("HELLO", visit.say("hello"))
        }
    }

    private class Always(private val port: Int) : ProxySelector() {
        override fun select(uri: URI) =
            listOf(Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved("127.0.0.1", port)))

        override fun connectFailed(uri: URI, address: SocketAddress, failure: IOException) = Unit
    }
}
