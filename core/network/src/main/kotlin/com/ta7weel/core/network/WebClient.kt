package com.ta7weel.core.network

import com.ta7weel.core.model.ErrorCode
import java.io.IOException
import java.net.ConnectException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.Socket
import java.net.SocketAddress
import java.net.URI
import java.net.UnknownHostException
import java.security.cert.CertificateException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLPeerUnverifiedException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * The only thing in Ta7weel that connects to the internet.
 *
 * Every address passes [guard] before anything is sent to it, including each one a server redirects to. After
 * the name has been looked up, only public addresses are left to connect to. So a public name cannot lead into
 * the home network either.
 *
 * It says that it is Ta7weel and which version, and sends no cookies and no address of the page before.
 */
class WebClient(
    private val guard: AddressGuard,
    version: String,
    private val lookUp: Dns = Dns.SYSTEM,
    private val isAllowed: (InetAddress) -> Boolean = PublicAddress::isPublic,
    /** How long a server may be silent. A slow one that keeps sending is fine. */
    patience: Duration = 30.seconds,
    /** Connects a tunnel to an address that is allowed, within a number of milliseconds. */
    private val dial: (InetSocketAddress, Int) -> Socket = ::dialDirectly
) {
    private val userAgent = "Ta7weel/$version (Android)"

    private val proxies = PhoneProxies()

    private val client = OkHttpClient.Builder()
        // OkHttp would follow without asking anyone. CheckedRedirects does it instead.
        .followRedirects(false)
        .followSslRedirects(false)
        .dns(::publicAddresses)
        .proxySelector(proxies)
        .connectTimeout(CONNECT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(patience.inWholeMilliseconds, TimeUnit.MILLISECONDS)
        .build()
    private val secure = client.newBuilder().addInterceptor(CheckedRedirects(allowHttp = false)).build()
    private val withHttp = client.newBuilder().addInterceptor(CheckedRedirects(allowHttp = true)).build()

    /** For libraries that make their own requests. [allowHttp] only when the user accepted that for this link. */
    fun calls(allowHttp: Boolean): Call.Factory = if (allowHttp) withHttp else secure

    /**
     * Sends [request] and gives the answer to [use], on a thread that may wait. Cancelling ends the connection at
     * once. Whatever goes wrong on the way is a [WebProblem].
     */
    suspend fun <T> open(request: Request, allowHttp: Boolean, use: suspend (Response) -> T): T = coroutineScope {
        val call = calls(allowHttp).newCall(request)
        val ending = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                call.cancel()
            }
        }
        try {
            withContext(Dispatchers.IO) { answer(call).use { use(it) } }
        } catch (e: IOException) {
            // A connection that was ended by the cancellation looks like one that broke.
            currentCoroutineContext().ensureActive()
            throw e
        } finally {
            ending.cancel()
        }
    }

    /** A door for a program that makes its own requests. It lets nothing through that this client would refuse. */
    fun tunnel(): WebTunnel {
        val isIpv6Silent = AtomicBoolean()
        val hasIpv6Answered = AtomicBoolean()
        return WebTunnel { host, port, way ->
            if (way == WebTunnel.Way.OnlyIpv6) {
                // Some networks promise IPv6 and then swallow it. Waiting for that once is enough.
                if (isIpv6Silent.get()) throw explain(ConnectException("No IPv6"))
                try {
                    connect(host, port, way).also { hasIpv6Answered.set(true) }
                } catch (e: WebProblem) {
                    // Where it has worked before, this is only a bad moment. YouTube may refuse the other address.
                    if (e.canRetry && !hasIpv6Answered.get()) isIpv6Silent.set(true)
                    throw e
                }
            } else {
                connect(host, port, way)
            }
        }
    }

    private fun connect(host: String, port: Int, way: WebTunnel.Way): Socket {
        val url = HttpUrl.Builder().scheme("https").host(host).port(port).build()
        check(url, allowHttp = false)
        val proxy = proxies.select(url.toUri()).first()
        val address = proxy.address() as? InetSocketAddress
        if (proxy.type() == Proxy.Type.DIRECT) return connectToAny(host, port, way)
        val socket = if (proxy.type() == Proxy.Type.SOCKS) Socket(proxy) else Socket()
        try {
            when (proxy.type()) {
                Proxy.Type.HTTP -> {
                    val place = checkNotNull(address)
                    socket.connect(InetSocketAddress(place.hostString, place.port), CONNECT_MILLIS)
                    askProxy(socket, host, port)
                }

                // Looks the name up by itself.
                else -> socket.connect(InetSocketAddress.createUnresolved(host, port), CONNECT_MILLIS)
            }
            return socket
        } catch (e: IOException) {
            socket.close()
            throw explain(e)
        }
    }

    /** A site often has several servers, and one of them can be down. */
    private fun connectToAny(host: String, port: Int, way: WebTunnel.Way): Socket {
        var failure: IOException = UnknownHostException("No address")
        val places = try {
            placesFor(way, publicAddresses(host))
        } catch (e: IOException) {
            throw explain(e)
        }
        val patience = when {
            way == WebTunnel.Way.OnlyIpv6 -> IPV6_MILLIS
            places.size > 1 -> ONE_OF_SEVERAL_MILLIS
            else -> CONNECT_MILLIS
        }
        for (place in places) {
            try {
                return dial(InetSocketAddress(place, port), patience)
            } catch (e: IOException) {
                failure = e
            }
        }
        throw explain(failure)
    }

    private fun askProxy(socket: Socket, host: String, port: Int) {
        socket.getOutputStream().write("CONNECT $host:$port HTTP/1.1\r\nHost: $host:$port\r\n\r\n".toByteArray())
        socket.soTimeout = CONNECT_MILLIS
        val answer = WebTunnel.readHead(socket.getInputStream()).first()
        socket.soTimeout = 0
        if (answer.split(' ').getOrNull(1) != "200") throw IOException("The proxy of the phone says $answer")
    }

    private fun answer(call: Call): Response = try {
        call.execute()
    } catch (e: IOException) {
        throw explain(e)
    }

    private fun check(url: HttpUrl, allowHttp: Boolean) {
        val refused = guard.refuse(url.toString())
            ?: ErrorCode.InsecureLink.takeIf { !url.isHttps && !allowHttp }
            // A host that is a number is never looked up, so publicAddresses does not see it.
            ?: ErrorCode.PrivateAddress.takeIf { isNumeric(url.host) && !isAllowed(InetAddress.getByName(url.host)) }
        if (refused != null) throw WebProblem(refused, "Refused an address", address = url.toString())
        if (proxies.select(url.toUri()).any { it.type() != Proxy.Type.DIRECT }) checkForProxy(url.host)
    }

    /** A proxy looks names up by itself, so nobody else would see where they lead. */
    private fun checkForProxy(host: String) {
        try {
            publicAddresses(host)
        } catch (_: UnknownHostException) {
            // Only the proxy knows this name.
        }
    }

    private fun isNumeric(host: String) = ':' in host || host.all { it.isDigit() || it == '.' }

    private fun publicAddresses(name: String): List<InetAddress> {
        val all = lookUp.lookup(name)
        val allowed = all.filter(isAllowed)
        if (all.isNotEmpty() && allowed.isEmpty()) {
            throw WebProblem(ErrorCode.PrivateAddress, "The name leads into a private network")
        }
        return allowed
    }

    private inner class CheckedRedirects(private val allowHttp: Boolean) : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            var request = chain.request().newBuilder().header("User-Agent", userAgent).build()
            repeat(MAX_REDIRECTS + 1) {
                check(request.url, allowHttp)
                val response = chain.proceed(request)
                val target = target(response) ?: return response
                response.close()
                request = request.newBuilder().url(target).build()
            }
            throw WebProblem(ErrorCode.LinkExpired, "More than $MAX_REDIRECTS redirects")
        }

        /** Null when the answer is not a redirect. */
        private fun target(response: Response): HttpUrl? {
            if (response.code !in redirects) return null
            val location = response.header("Location") ?: return null
            // Some sites send phones to an address that opens their app.
            return response.request.url.resolve(location)
                ?: throw WebProblem(ErrorCode.LinkExpired, "Redirected to something that is no web address")
        }
    }

    /** The proxy the user has set up for the phone. It may well be in the home network, because they chose it. */
    private inner class PhoneProxies : ProxySelector() {
        override fun select(uri: URI): List<Proxy> {
            val proxies = getDefault()?.select(uri).orEmpty().ifEmpty { listOf(Proxy.NO_PROXY) }
            return proxies.map(::withKnownAddress)
        }

        /** OkHttp would look up its name with [publicAddresses]. */
        private fun withKnownAddress(proxy: Proxy): Proxy {
            val address = proxy.address() as? InetSocketAddress
            if (address == null || !address.isUnresolved) return proxy
            return Proxy(proxy.type(), InetSocketAddress(address.hostString, address.port))
        }

        override fun connectFailed(uri: URI, address: SocketAddress, failure: IOException) {
            getDefault()?.connectFailed(uri, address, failure)
        }
    }

    companion object {
        private const val CONNECT_SECONDS = 20L
        private const val CONNECT_MILLIS = CONNECT_SECONDS.toInt() * 1000
        private const val IPV6_MILLIS = 6_000

        /** Both together are shorter than what the program behind the tunnel waits for. */
        private const val ONE_OF_SEVERAL_MILLIS = 7_000
        private const val MOST_PLACES = 2
        private const val MAX_REDIRECTS = 10
        private val redirects = setOf(301, 302, 303, 307, 308)

        /** What a broken request means. [WebProblem]s can be inside the exceptions of other libraries. */
        fun explain(failure: IOException): WebProblem {
            val causes = generateSequence<Throwable>(failure) { it.cause }.take(MAX_CAUSES).toList()
            causes.firstNotNullOfOrNull { it as? WebProblem }?.let { return it }
            if (causes.any { it is CertificateException || it is SSLPeerUnverifiedException }) {
                return WebProblem(ErrorCode.InsecureLink, "The certificate is not valid", cause = failure)
            }
            return WebProblem(
                ErrorCode.ServerProblem,
                "The connection broke",
                canRetry = true,
                isPassing = true,
                cause = failure
            )
        }

        /**
         * Where to connect to, the best first. Usually IPv4, because a name can have an address of the newer kind that
         * this network cannot reach.
         */
        internal fun placesFor(way: WebTunnel.Way, addresses: List<InetAddress>): List<InetAddress> = when (way) {
            WebTunnel.Way.Usual -> addresses.sortedByDescending { it is Inet4Address }
            WebTunnel.Way.OnlyIpv6 -> addresses.filter { it is Inet6Address }
        }.take(MOST_PLACES)

        private const val MAX_CAUSES = 10
    }
}

private fun dialDirectly(place: InetSocketAddress, patience: Int): Socket {
    val socket = Socket()
    try {
        socket.connect(place, patience)
        return socket
    } catch (e: IOException) {
        socket.close()
        throw e
    }
}
