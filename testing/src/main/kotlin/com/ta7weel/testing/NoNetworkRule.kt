package com.ta7weel.testing

import java.io.IOException
import java.net.Proxy
import java.net.ProxySelector
import java.net.Socket
import java.net.SocketAddress
import java.net.SocketException
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.rules.ExternalResource

/**
 * Fails a test in which anything tries to connect to anything.
 *
 * It stands where every connection has to pass. HTTP clients, OkHttp too, ask for a proxy before they even look
 * up the name of the server. Everything else needs a socket. Java allows only one trap for sockets and never
 * takes it away, so the other tests of the same module cannot use the network either.
 */
class NoNetworkRule : ExternalResource() {
    private val attempts get() = Companion.attempts
    private var before: ProxySelector? = null

    override fun before() {
        attempts.clear()
        before = ProxySelector.getDefault()
        ProxySelector.setDefault(NoProxy)
        trapSockets()
    }

    override fun after() {
        ProxySelector.setDefault(before)
        assertUnused()
    }

    /** Called at the end by itself. Call it earlier to see which step connected. */
    fun assertUnused() {
        if (attempts.isNotEmpty()) throw AssertionError("The network was used: $attempts")
    }

    /** For the test of this rule. Returns what was caught, and forgets it. */
    fun takeAttempts(): List<String> = attempts.toList().also { attempts.clear() }

    private object NoProxy : ProxySelector() {
        override fun select(uri: URI): List<Proxy> = refuse(uri.toString())

        override fun connectFailed(uri: URI, address: SocketAddress, failure: IOException) = Unit
    }

    private companion object {
        val attempts = CopyOnWriteArrayList<String>()
        var trapped = false

        fun refuse(what: String): Nothing {
            attempts += what
            throw IllegalStateException("No connections in this test: $what")
        }

        @Synchronized
        fun trapSockets() {
            if (trapped) return
            try {
                @Suppress("DEPRECATION")
                Socket.setSocketImplFactory { refuse("a socket") }
            } catch (e: SocketException) {
                throw IllegalStateException("Another part of the test has replaced the sockets", e)
            }
            trapped = true
        }
    }
}
