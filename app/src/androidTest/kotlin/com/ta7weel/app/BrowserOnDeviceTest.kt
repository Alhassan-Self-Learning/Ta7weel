package com.ta7weel.app

import android.content.res.Configuration
import android.graphics.Bitmap
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.webkit.CookieManager
import android.webkit.WebView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ta7weel.core.jobs.JobSnapshot
import com.ta7weel.core.model.JobState
import com.ta7weel.engine.api.DownloadOptions
import java.io.FileNotFoundException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The browser with Android's real WebView, from the button on the first screen to the saved file.
 *
 * The WebView sends everything through a proxy, which is the server of this test. So it sees every address that any
 * page asks for, and nothing leaves the emulator.
 */
@RunWith(AndroidJUnit4::class)
class BrowserOnDeviceTest {
    private val application = ApplicationProvider.getApplicationContext<Ta7weelApplication>()
    private val jobs = application.jobSystem
    private lateinit var app: ActivityScenario<MainActivity>

    @Before
    fun start() {
        asked.clear()
        pages.clear()
        throughProxy(true)
        TestServer.set(application, "127.0.0.1")
        app = ActivityScenario.launch(MainActivity::class.java)
        OnScreen.waitFor("Browse for videos")
        OnScreen.click("Browse for videos")
        OnScreen.waitFor("Find a video")
    }

    @After
    fun close() {
        app.close()
        TestServer.set(application, null)
        throughProxy(false)
    }

    private fun go(text: String) {
        OnScreen.type(text)
        OnScreen.enter()
    }

    /** Opens a page with [body], and waits until it is there. */
    private fun show(path: String, body: String) {
        pages["/$path"] = "<!doctype html><title>Page $path</title><body>$body</body>"
        go("http://${TestServer.HOST}:${server.port}/$path")
        waitForTitle("Page $path")
    }

    private fun waitForTitle(title: String) = OnScreen.waitUntil("the page \"$title\", asked for $asked", 60) {
        OnScreen.onMain { webView()?.title == title }
    }

    private fun webView(): WebView? = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { it.webView() }

    private fun View.webView(): WebView? = when (this) {
        is WebView -> this
        is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).webView() }
        else -> null
    }

    private fun run(script: String): String {
        val answer = CompletableFuture<String>()
        OnScreen.onMain { checkNotNull(webView()).evaluateJavascript(script, answer::complete) }
        return answer.get(20, TimeUnit.SECONDS)
    }

    /** Takes the first video of the page, and waits for the file. */
    private fun download(): JobSnapshot {
        OnScreen.waitFor("Download video", seconds = 60)
        // The download goes to the server itself. Only its made-up name is known there.
        throughProxy(false)
        asked.clear()
        OnScreen.click("Download video")
        OnScreen.waitFor("Download anyway")
        return finish { OnScreen.click("Download anyway") }
    }

    private fun finish(start: () -> Unit): JobSnapshot = runBlocking {
        val before = jobs.jobs.first().map { it.job.id }.toSet()
        start()
        val ended = setOf(JobState.Done, JobState.Failed, JobState.Paused)
        withTimeout(2.minutes) {
            jobs.jobs.first { all -> all.any { it.job.id !in before && it.job.state in ended } }
        }.first { it.job.id !in before }
    }

    private fun assertPlays(done: JobSnapshot) {
        assertEquals("${done.job}", JobState.Done, done.job.state)
        val file = Uri.parse(done.outputs.single().uri)
        val extractor = MediaExtractor().apply { setDataSource(application, file, null) }
        val types = (0 until extractor.trackCount).map { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME) }
        extractor.release()
        application.contentResolver.delete(file, null, null)
        assertTrue("$types", "video/avc" in types)
    }

    /** The address says nothing. Only how the player asks for it does. */
    @Test
    fun aVideoOnAPageIsFoundAndSaved() {
        show("film", "<script>document.cookie = 'who=me'</script><video src=/watch/1 preload=auto controls></video>")
        OnScreen.waitUntil("the player asks for the whole video", 60) {
            asked.any { it.path == "/watch/1" && it.headers["Range"] == "bytes=0-" }
        }
        val done = download()
        assertEquals("http://${TestServer.HOST}:${server.port}/", DownloadOptions.fromJson(done.job.options)?.referer)
        assertPlays(done)
        assertEquals("Page film.mp4", done.outputs.single().name)
        val request = asked.first { it.path == "/watch/1" }
        assertEquals("http://${TestServer.HOST}:${server.port}/", request.headers["Referer"])
        assertNull("Cookies of the page stay in the page", request.headers["Cookie"])
        // Still on the page, for the next one.
        OnScreen.waitFor("Download video")
    }

    @Test
    fun aStreamThatAPlayerLoadsIsFoundAndSaved() {
        show("stream", "<script>fetch('/hls/index.m3u8').then(function () { return fetch('/hls/big.m3u8') })</script>")
        assertPlays(download())
    }

    /** Many players start with an empty address, which the WebView completes to the one of the page. */
    @Test
    fun aPlayerWithoutAVideoIsNotThePage() {
        show(
            "empty",
            "<video src></video><video src=''></video><video><source src=''></video>" +
                "<video id=later preload=auto></video>" +
                "<script>var one = document.getElementById('later'); one.src = ''; one.load()</script>"
        )
        OnScreen.waitFor("No video yet")
        // The browser looks again every moment, so give it some.
        Thread.sleep(LOOKS_MILLIS)
        OnScreen.waitFor("No video yet", seconds = 1)
        run("document.getElementById('later').src = '/watch/1'; 0")
        assertPlays(download())
        assertTrue("$asked", asked.any { it.path == "/watch/1" })
        assertEquals("$asked", emptyList<Asked>(), asked.filter { it.path == "/empty" })
    }

    /** What one page had is not offered on the next. */
    @Test
    fun eachPageHasItsOwnVideos() {
        show("film", "<video src=/watch/1 preload=auto></video>")
        OnScreen.waitFor("Download video", seconds = 60)
        show("text", "<p>Nothing to see</p>")
        OnScreen.waitFor("No video yet")
        OnScreen.clickDescribed("Back")
        waitForTitle("Page film")
        OnScreen.waitFor("Download video", seconds = 60)
    }

    /** The promise of the plan, also while browsing: these sites get no request at all. */
    @Test
    fun theOtherPlatformsAreNeverAsked() {
        show(
            "links",
            "<a id=link href=http://www.facebook.com/watch/1>A</a><a id=moved href=/to-facebook>B</a>" +
                "<img src=http://www.facebook.com/a.png><script src=http://telegram.org/a.js></script>" +
                "<iframe src=http://www.reddit.com/></iframe>" +
                "<script>fetch('http://www.snapchat.com/a').catch(function () { })</script>"
        )
        run("fetch('http://www.threads.net/a').catch(function () { }); 0")
        listOf("link", "moved").forEach { id ->
            run("document.getElementById('$id').click()")
            OnScreen.waitFor("Save it in Facebook first")
            OnScreen.click("Close", last = true)
            // It slides away first, and would take the next sheet with it.
            OnScreen.waitUntil("no sheet", 20) {
                OnScreen.onMain { "Save it in Facebook first" !in OnScreen.visibleTexts() }
            }
            OnScreen.waitFor("No video yet")
        }
        assertTrue("$asked", asked.any { it.path == "/to-facebook" })
        assertEquals("$asked", emptyList<Asked>(), asked.filter { one -> others.any { it in one.host } })
    }

    @Test
    fun wordsAreSearchedForWithDuckDuckGo() {
        go("castles in Oman")
        OnScreen.waitUntil("a request to DuckDuckGo, asked for $asked", 60) {
            asked.any { it.host == "duckduckgo.com" }
        }
    }

    @Test
    fun thePhoneItselfAndItsNetworkAreOutOfReach() {
        listOf("http://127.0.0.1:${server.port}/", "http://192.168.1.1/", "http://localhost/").forEach {
            go(it)
            OnScreen.waitFor("This address is not on the internet, or it is not complete.")
        }
        assertEquals(emptyList<Asked>(), asked.toList())
    }

    @Test
    fun nothingOfAPageIsLeftAfterClosing() {
        val remember = "<script>document.cookie = 'who=me; max-age=9999'; localStorage.setItem('who', 'me');" +
            "indexedDB.open('who')</script>"
        show("remember", remember)
        assertEquals("\"who=me me\"", run("document.cookie + ' ' + localStorage.getItem('who')"))
        OnScreen.clickDescribed("Close the browser")
        OnScreen.waitFor("Browse for videos")
        OnScreen.waitUntil("no cookies", 20) { OnScreen.onMain { !CookieManager.getInstance().hasCookies() } }
        OnScreen.click("Browse for videos")
        OnScreen.waitFor("Find a video")
        show("again", "<p>Again</p>")
        assertEquals("\" null\"", run("document.cookie + ' ' + localStorage.getItem('who')"))
        assertFalse(OnScreen.onMain { checkNotNull(webView()).canGoBack() })
    }

    /** Touches the middle of the page like a finger, because pages can tell that from a click of a script. */
    private fun touchPage(seconds: Double = 0.05) {
        val (x, y) = OnScreen.onMain {
            val page = checkNotNull(webView())
            val corner = IntArray(2).also(page::getLocationOnScreen)
            corner[0] + page.width / 2f to corner[1] + page.height / 2f
        }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val start = SystemClock.uptimeMillis()
        fun send(action: Int) = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, y, 0).let {
            it.source = InputDevice.SOURCE_TOUCHSCREEN
            instrumentation.sendPointerSync(it)
            it.recycle()
        }
        send(MotionEvent.ACTION_DOWN)
        Thread.sleep((seconds * 1000).toLong())
        send(MotionEvent.ACTION_UP)
    }

    private fun everywhere(tag: String, attributes: String, inside: String = "") =
        "<$tag style='position:fixed;top:0;left:0;width:100%;height:100%' $attributes>$inside</$tag>"

    /** The trick of many video sites: a tap on "play" also opens an advertisement. */
    @Test
    fun aPopUpStaysClosedUntilSomebodyWantsIt() {
        show("play", everywhere("button", "onclick=\"window.open('http://win.example.net/prize')\"", "Play"))
        touchPage()
        OnScreen.waitFor("This page wants to open win.example.net. It can be an advertisement.", seconds = 60)
        assertEquals("$asked", emptyList<Asked>(), asked.filter { it.host == "win.example.net" })
        assertEquals("Page play", OnScreen.onMain { webView()?.title })
        OnScreen.click("Stay here")
        touchPage()
        OnScreen.waitFor("Stay here")
        OnScreen.click("Open")
        OnScreen.waitUntil("the other site, asked for $asked", 60) { asked.any { it.host == "win.example.net" } }
    }

    @Test
    fun aKnownAdvertisementIsNeitherLoadedNorOpened() {
        val body = "<img src=http://cdn.popads.net/a.png><script src=http://www.popads.net/a.js></script>" +
            everywhere("button", "onclick=\"document.title='Tapped';window.open('http://popads.net/b')\"", "Play")
        show("ads", body)
        touchPage()
        waitForTitle("Tapped")
        // The same way as the window above, so it would have come by now.
        run("fetch('/end')")
        OnScreen.waitUntil("the last request", 60) { asked.any { it.path == "/end" } }
        assertEquals("$asked", emptyList<Asked>(), asked.filter { "popads" in it.host })
        assertFalse(OnScreen.onMain { "Stay here" in OnScreen.visibleTexts() })

        OnScreen.clickDescribed("More for this page")
        OnScreen.waitFor("Block advertisements")
        OnScreen.click("Block advertisements")
        OnScreen.waitUntil("the picture, asked for $asked", 60) { asked.any { it.host == "cdn.popads.net" } }
        OnScreen.clickDescribed("More for this page")
        OnScreen.waitFor("Block advertisements")
        OnScreen.click("Block advertisements")
    }

    @Test
    fun aLinkForANewWindowOpensATabAndBackReturns() {
        pages["/next"] = "<!doctype html><title>Page next</title><body>Next</body>"
        show("links", everywhere("a", "target=_blank href=/next", "Next"))
        touchPage()
        waitForTitle("Page next")
        OnScreen.clickDescribed("Back")
        waitForTitle("Page links")
    }

    @Test
    fun aVideoFillsTheScreenAlsoWhenThePhoneTurns() {
        val open = "onclick=\"document.querySelector('video').requestFullscreen()\""
        show("film", "<video src=/watch/1 preload=auto></video>" + everywhere("button", open, "Full"))
        OnScreen.waitUntil("the size of the video", 60) {
            run("document.querySelector('video').videoWidth") !in listOf("0", "null")
        }
        touchPage()
        OnScreen.waitUntil("a wide screen", 60) {
            var isWide = false
            app.onActivity {
                isWide = it.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            }
            isWide
        }
        // The page moves to the new screen, so for a moment it is on none.
        OnScreen.waitUntil("the page on the wide screen", 60) { OnScreen.onMain { webView() != null } }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        assertEquals("true", run("!!document.fullscreenElement"))
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        OnScreen.waitUntil("the page again", 60) {
            OnScreen.onMain { webView() != null } && run("!!document.fullscreenElement") == "false"
        }
        assertEquals("Page film", OnScreen.onMain { webView()?.title })
        OnScreen.waitFor("Download video")
    }

    @Test
    fun aPictureCanBeHeldAndSaved() {
        show("fort", everywhere("img", "src=/picture.png"))
        OnScreen.waitUntil("the picture", 60) { run("document.querySelector('img').naturalWidth") == "400" }
        touchPage(seconds = 1.5)
        OnScreen.waitFor("Download the picture", seconds = 60)
        throughProxy(false)
        OnScreen.click("Download the picture")
        OnScreen.waitFor("Download anyway")
        val done = finish { OnScreen.click("Download anyway") }
        assertEquals("${done.job}", JobState.Done, done.job.state)
        assertEquals("Page fort.png", done.outputs.single().name)
        application.contentResolver.delete(Uri.parse(done.outputs.single().uri), null, null)
    }

    private data class Asked(val host: String, val path: String, val headers: Map<String, String>) {
        override fun toString() = host + path
    }

    companion object {
        private const val LOOKS_MILLIS = 4_000L
        private val server = MockWebServer()
        private val asked = CopyOnWriteArrayList<Asked>()
        private val pages = ConcurrentHashMap<String, String>()
        private val others = listOf("facebook", "snapchat", "reddit", "threads", "telegram", "whatsapp")
        private val parts = listOf("http", "https").flatMap { listOf("$it.proxyHost", "$it.proxyPort") }

        /** A WebView reads this when the first one starts, and keeps it. The rest of the app reads it every time. */
        private fun throughProxy(isOn: Boolean) = parts.forEach {
            if (isOn) {
                System.setProperty(it, if (it.endsWith("Port")) "${server.port}" else "127.0.0.1")
            } else {
                System.clearProperty(it)
            }
        }

        @BeforeClass
        @JvmStatic
        fun startServer() {
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val isTunnel = request.method == "CONNECT"
                    val host = if (isTunnel) request.target.substringBefore(':') else request.url.host
                    val path = if (isTunnel) "" else request.url.encodedPath
                    asked += Asked(host, path, request.headers.toMap())
                    return if (host == TestServer.HOST) answer(path) else MockResponse.Builder().code(502).build()
                }
            }
            server.start()
        }

        @AfterClass
        @JvmStatic
        fun stopServer() = server.close()

        private fun answer(path: String): MockResponse {
            val answer = MockResponse.Builder()
            pages[path]?.let { return answer.setHeader("Content-Type", "text/html").body(it).build() }
            return when (path) {
                "/to-facebook" -> answer.code(302).setHeader("Location", "http://www.facebook.com/watch/2").build()

                "/picture.png" -> answer.setHeader("Content-Type", "image/png").body(picture()).build()

                "/watch/1" -> answer.setHeader(
                    "Content-Type",
                    "video/mp4"
                ).body(asset("samples/clip-1080p.mp4")).build()

                else -> try {
                    answer.body(asset(path.drop(1))).build()
                } catch (_: FileNotFoundException) {
                    answer.code(404).build()
                }
            }
        }

        private fun picture(): Buffer {
            val picture = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)
            return Buffer().also { picture.compress(Bitmap.CompressFormat.PNG, 100, it.outputStream()) }
        }

        private fun asset(name: String) = Buffer().write(
            InstrumentationRegistry.getInstrumentation().context.assets.open(name).use { it.readBytes() }
        )
    }
}
