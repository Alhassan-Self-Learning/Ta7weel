package com.ta7weel.core.network

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.Collections
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import okio.ByteString.Companion.encodeUtf8
import okio.ByteString.Companion.toByteString

/**
 * A door to the internet for a program that cannot use [WebClient]. The program is told to use it as its proxy.
 *
 * Every connection is checked like one of [WebClient]. What goes through stays encrypted between the program and the
 * site, and nothing without encryption goes through. The door only listens inside the phone. Other apps could reach it
 * there, so it asks for a password that is new each time.
 */
class WebTunnel(
    /**
     * Connects to a host that may be reached, and throws a [WebProblem] for any other. In the app this is always the
     * one of [WebClient.tunnel].
     */
    private val connect: (host: String, port: Int, way: Way) -> Socket
) : Closeable {
    /**
     * A phone often has two addresses on the internet, an older short one and a newer long one. A site can turn away
     * one of them and answer the other, so the program may choose. Both ways have the same checks.
     */
    enum class Way { Usual, OnlyIpv6 }

    private val door = ServerSocket(0, WAITING, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
    private val password = ByteArray(PASSWORD_BYTES).also(SecureRandom()::nextBytes).toByteString().hex()
    private val expected = Way.entries.associateBy { "Basic " + "${it.user}:$password".encodeUtf8().base64() }
    private val open: MutableSet<Socket> = Collections.synchronizedSet(mutableSetOf())

    @Volatile
    private var isClosed = false

    /** Where the program finds its proxy. */
    val address = addressOf(Way.Usual)

    /** The same door for a program that wants the site to see the newer address of the phone. */
    val addressOfIpv6 = addressOf(Way.OnlyIpv6)

    private fun addressOf(way: Way) = "http://${way.user}:$password@127.0.0.1:${door.localPort}"

    init {
        run("Ta7weelDoor") {
            var failures = 0
            while (!isClosed) {
                val visitor = try {
                    door.accept()
                } catch (e: IOException) {
                    // One visitor who hangs up at once must not shut out those after them.
                    if (door.isClosed || ++failures > MOST_FAILURES) throw e
                    continue
                }
                failures = 0
                run("Ta7weelTunnel") { serve(visitor) }
            }
        }
    }

    private fun run(name: String, work: () -> Unit) = thread(isDaemon = true, name = name) {
        try {
            work()
        } catch (_: IOException) {
            // One of the two has hung up, or the door is closed.
        }
    }

    private fun serve(visitor: Socket) = keep(visitor) {
        visitor.soTimeout = GREETING_MILLIS
        val request = readHead(visitor.getInputStream())
        val target = targetOf(request.first())
        val way = request.firstNotNullOfOrNull { wayOf(it) }
        when {
            way == null -> visitor.answer("407 Proxy Authentication Required")

            target == null -> visitor.answer("403 Forbidden")

            else -> {
                val site = try {
                    connect(target.first, target.second, way)
                } catch (e: WebProblem) {
                    visitor.answer(if (e.canRetry) "502 Bad Gateway" else "403 Forbidden")
                    return@keep
                } catch (_: IOException) {
                    visitor.answer("502 Bad Gateway")
                    return@keep
                }
                keep(site) {
                    visitor.answer("200 Connection established")
                    visitor.soTimeout = 0
                    val back = run("Ta7weelTunnelBack") { pass(site, visitor) }
                    pass(visitor, site)
                    back.join()
                }
            }
        }
    }

    private fun keep(socket: Socket, use: () -> Unit) = socket.use {
        open += socket
        // Closing the door may have looked at the list just before.
        if (!isClosed) use()
        open -= socket
    }

    /** Null for a [line] without the password. */
    private fun wayOf(line: String): Way? {
        val (name, value) = line.split(": ", limit = 2).takeIf { it.size == 2 } ?: return null
        return expected[value.trim()].takeIf { name.equals("Proxy-Authorization", ignoreCase = true) }
    }

    /** Copies until one side has nothing more to say, and tells the other. */
    private fun pass(from: Socket, to: Socket) {
        try {
            from.getInputStream().copyTo(to.getOutputStream())
            to.shutdownOutput()
        } catch (_: IOException) {
            from.closeQuietly()
            to.closeQuietly()
        }
    }

    private fun Socket.answer(status: String) {
        val more = if (status.startsWith("407")) "Proxy-Authenticate: Basic realm=\"Ta7weel\"\r\n" else ""
        getOutputStream().write("HTTP/1.1 $status\r\n$more\r\n".toByteArray())
    }

    /** Ends every connection too. */
    override fun close() {
        isClosed = true
        door.close()
        synchronized(open) { open.toList() }.forEach { it.closeQuietly() }
    }

    internal companion object {
        private val Way.user get() = if (this == Way.OnlyIpv6) "ta7weel6" else "ta7weel"
        private const val PASSWORD_BYTES = 24
        private const val WAITING = 50
        private const val MOST_FAILURES = 100
        private const val LONGEST_HEAD = 16 * 1024
        private val GREETING_MILLIS = TimeUnit.SECONDS.toMillis(20).toInt()
        private val order = Regex("CONNECT ([A-Za-z0-9.-]{1,253}):([0-9]{1,5}) HTTP/1\\.[01]")
        private const val SECURE_PORT = 443

        private fun targetOf(line: String): Pair<String, Int>? {
            val (host, port) = order.matchEntire(line)?.destructured ?: return null
            return if (port.toInt() == SECURE_PORT) host.lowercase() to SECURE_PORT else null
        }

        /** The lines before the first empty one. Reads no further, because the next bytes are for the other side. */
        fun readHead(input: InputStream): List<String> {
            val head = StringBuilder()
            while (!head.endsWith("\r\n\r\n")) {
                val next = input.read()
                if (next < 0 || head.length > LONGEST_HEAD) throw IOException("No complete request")
                head.append(next.toChar())
            }
            return head.removeSuffix("\r\n\r\n").split("\r\n")
        }

        private fun Socket.closeQuietly() = try {
            close()
        } catch (_: IOException) {
            // Closed is closed.
        }
    }
}
