package com.ta7weel.source.open

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.ta7weel.core.network.WebClient
import com.ta7weel.source.api.Link
import com.ta7weel.source.api.LinkClassifier
import com.ta7weel.source.api.LinkGuard
import com.ta7weel.source.api.OpenSources
import com.ta7weel.source.api.RemoteItem
import com.ta7weel.source.api.Resolution
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.rules.ExternalResource

/** Plays every platform at once, with the real client, the real list and the real resolvers. */
class Platforms : ExternalResource() {
    private val server = MockWebServer()
    private val list = ApplicationProvider.getApplicationContext<Context>().assets.open("platforms.json")
        .use { it.readBytes().decodeToString() }
    private var classifier = LinkClassifier.parse(list)
    private val web = WebClient(
        LinkGuard { classifier },
        "1",
        lookUp = { listOf(InetAddress.getByName("127.0.0.1")) },
        isAllowed = { true }
    )
    private val answers = mutableMapOf<String, MockResponse>()
    var time = 1_800_000_000_000

    /** Everything that was asked for, as host and path. */
    val asked = CopyOnWriteArrayList<String>()

    /** The same with the whole address. */
    val addresses = CopyOnWriteArrayList<String>()

    private lateinit var sources: OpenSources

    public override fun before() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val place = request.url.host + request.url.encodedPath
                asked += place
                addresses += request.url.toString()
                return answers[place] ?: MockResponse.Builder().code(404).body("{\"error\":\"Not found\"}").build()
            }
        }
        server.start()
        val open = OpenWeb(web, origin = ::origin, now = { time })
        sources = OpenSources({ classifier }, OpenPlatforms.resolvers(open) { classifier })
    }

    public override fun after() = server.close()

    fun origin(host: String) = "http://$host:${server.port}"

    /** What the server says at [place], which is a host and a path. */
    fun answer(place: String, body: String = "", status: Int = 200, vararg headers: Pair<String, String>) {
        answers[place] = MockResponse.Builder().code(status)
            .apply { headers.forEach { (name, value) -> setHeader(name, value) } }
            .body(body.replace("{origin}", origin(place.substringBefore('/'))))
            .build()
    }

    /** Changes the route of one platform in the list, as a developer would. The others are on. */
    fun switchOff(id: String) {
        val entry = Regex("\"id\": \"$id\".*?\"route\": \"open\"", RegexOption.DOT_MATCHES_ALL)
        classifier = LinkClassifier.parse(entry.replace(list) { it.value.replace("\"open\"", "\"off\"") })
    }

    /** Makes a host say that it runs [program]. */
    fun runs(host: String, program: String) {
        answer("$host/.well-known/nodeinfo", file("nodeinfo-list.json"))
        answer("$host/nodeinfo/2.0", """{"version":"2.0","software":{"name":"$program","version":"4.6.0"}}""")
    }

    fun find(address: String): OpenSources.Match? = sources.find(checkNotNull(Link.parse(address)) { address })

    fun resolve(address: String): Resolution {
        val found = checkNotNull(find(address)) { "Nobody knows $address" } as OpenSources.Match.On
        return runBlocking { found.source.resolve(checkNotNull(Link.parse(address)), allowHttp = true) }
    }

    fun items(address: String): Resolution.Items = resolve(address) as Resolution.Items

    companion object {
        fun file(name: String): String =
            checkNotNull(Platforms::class.java.getResource("/answers/$name")) { name }.readText()
    }
}

internal val Resolution.Items.names: List<String?> get() = items.map(RemoteItem::name)

internal val Resolution.Items.addresses: List<String> get() = items.map { it.link.address }
