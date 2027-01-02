package com.ta7weel.feature.intake.browser

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.model.MediaKind
import com.ta7weel.feature.intake.FakePlatform
import com.ta7weel.source.api.LinkClassifier
import com.ta7weel.testing.NoNetworkRule
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** What counts as a video of a page. How the WebView reports it is tested in BrowserOnDeviceTest. */
@RunWith(AndroidJUnit4::class)
class PageWatcherTest {
    @get:Rule
    val noNetwork = NoNetworkRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val youTube = FakePlatform("youtube")
    private val rules = PageRules(LinkClassifier.load(context), youTube.sources(context))
    private val watcher = PageWatcher(rules)
    private val page = "https://news.example.org/story/1"
    private val fromStart = mapOf("Range" to "bytes=0-")

    private fun ask(address: String, headers: Map<String, String> = emptyMap(), from: String? = page) =
        watcher.onRequest(address, isPage = false, headers, from)

    private fun openPage(address: String = page) {
        watcher.onRequest(address, isPage = true, emptyMap(), null)
        watcher.onPageShown()
    }

    /** As the WebView hands over the answer of the script. */
    private fun show(vararg entries: Map<String, Any>, from: String = page) =
        watcher.onElements(JSONObject.quote(JSONArray(entries.map { JSONObject(it) }).toString()), from)

    private fun element(address: String, width: Int = 0, height: Int = 0) =
        mapOf("address" to address, "element" to true, "width" to width, "height" to height)

    private val found get() = watcher.finds.value.map { it.link.address }

    @Test
    fun whatAPlayerAsksForIsFound() {
        openPage()
        ask("https://cdn.example.net/a/master.m3u8?token=1")
        ask("https://cdn.example.net/a/manifest.mpd")
        ask("https://cdn.example.net/film.mp4", fromStart)
        ask("https://cdn.example.net/get?id=7", fromStart)
        val streams = watcher.finds.value.filterIsInstance<PageFind.Media>().associate {
            it.link.address to it.isStream
        }
        assertEquals(
            mapOf(
                "https://cdn.example.net/a/master.m3u8?token=1" to true,
                "https://cdn.example.net/a/manifest.mpd" to true,
                "https://cdn.example.net/film.mp4" to false,
                "https://cdn.example.net/get?id=7" to false
            ),
            streams
        )
    }

    /** A player that puts a video together loads hundreds of them, and none is a video alone. */
    @Test
    fun partsAndPicturesAreNoVideos() {
        openPage()
        ask("https://cdn.example.net/a/part-1.ts")
        ask("https://cdn.example.net/a/part-2.ts", fromStart)
        ask("https://cdn.example.net/a/part-1.mp4")
        ask("https://cdn.example.net/a/part-1.mp4", mapOf("Range" to "bytes=0-4999"))
        ask("https://cdn.example.net/photo.jpg")
        ask("https://news.example.org/app.js")
        ask("https://news.example.org/watch?next=a.m3u8")
        assertEquals(emptyList<String>(), found)
    }

    @Test
    fun aSoundIsFoundAndComesAfterTheVideos() {
        openPage()
        ask("https://cdn.example.net/song.mp3", fromStart)
        ask("https://cdn.example.net/film.mp4", fromStart)
        show(element("https://cdn.example.net/radio") + ("sound" to true))
        assertEquals(
            listOf(
                "https://cdn.example.net/film.mp4" to MediaKind.Video,
                "https://cdn.example.net/song.mp3" to MediaKind.Audio,
                "https://cdn.example.net/radio" to MediaKind.Audio
            ),
            watcher.finds.value.map { it.link.address to (it as PageFind.Media).kind }
        )
    }

    @Test
    fun picturesAreOfferedWithTheLargestFirst() {
        openPage()
        val answer = JSONObject.quote(
            JSONArray(
                listOf(
                    mapOf("address" to "https://news.example.org/small.jpg", "width" to 300, "height" to 200),
                    mapOf("address" to "https://cdn.example.net/large", "width" to 1200, "height" to 800),
                    mapOf("address" to "https://news.example.org/small.jpg", "width" to 300, "height" to 200),
                    mapOf("address" to "data:image/png;base64,AAAA", "width" to 900, "height" to 900),
                    mapOf("address" to "https://video.xx.fbcdn.net/a.jpg", "width" to 900, "height" to 900)
                ).map { JSONObject(it) }
            ).toString()
        )
        val pictures = watcher.pictures(answer, page)
        assertEquals(
            listOf("https://cdn.example.net/large", "https://news.example.org/small.jpg"),
            pictures.map { it.link.address }
        )
        assertEquals(setOf(MediaKind.Image), pictures.map { it.kind }.toSet())
        assertEquals("https://news.example.org/", pictures.first().referer)
        assertEquals("They light no button", emptyList<String>(), found)
        assertEquals(emptyList<PageFind>(), watcher.pictures(answer, "https://www.youtube.com/post/1"))
    }

    @Test
    fun theSameVideoCountsOnceAndTheLargestComesFirst() {
        openPage()
        ask("https://cdn.example.net/ad.mp4", fromStart)
        repeat(3) { ask("https://cdn.example.net/film.mp4", fromStart) }
        show(
            element("https://cdn.example.net/ad.mp4", 320, 180),
            element("https://cdn.example.net/film.mp4#t=5", 1280, 720)
        )
        assertEquals(listOf("https://cdn.example.net/film.mp4#t=5", "https://cdn.example.net/ad.mp4"), found)
        val film = watcher.finds.value.first() as PageFind.Media
        assertEquals(1280 to 720, film.width to film.height)
    }

    @Test
    fun whatAPageNamesForSearchEnginesNeedsTheEndingOfAVideo() {
        openPage()
        show(
            mapOf("address" to "https://cdn.example.net/film.webm", "element" to false),
            mapOf("address" to "https://player.example.net/embed/5", "element" to false)
        )
        assertEquals(listOf("https://cdn.example.net/film.webm"), found)
    }

    @Test
    fun nothingHostileComesOutOfAPage() {
        openPage()
        show(
            element("blob:https://news.example.org/1"),
            element("file:///data/data/com.ta7weel.app/databases/history.mp4"),
            element("javascript:alert(1)"),
            element("http://192.168.1.1/a.mp4"),
            element("http://localhost/a.mp4"),
            element("https://youtube.com\\@evil.example/a.mp4"),
            element("https://video.xx.fbcdn.net/a.mp4"),
            element("https://rr1.googlevideo.com/videoplayback")
        )
        listOf("", "null", "7", "\"no json\"", "\"[7,null]\"", "undefined").forEach { watcher.onElements(it, page) }
        show(*Array(200) { element("https://cdn.example.net/$it.mp4") })
        assertEquals(30, found.size)
        assertEquals(setOf("cdn.example.net"), watcher.finds.value.map { it.link.host }.toSet())
    }

    @Test
    fun aNewPageStartsEmptyOnceItIsThere() {
        openPage()
        ask("https://cdn.example.net/old.mp4", fromStart)
        watcher.onRequest("https://news.example.org/story/2", isPage = true, emptyMap(), page)
        ask("https://cdn.example.net/new.mp4", fromStart)
        show(element("https://cdn.example.net/late.mp4"))
        assertEquals("The old page is still on the screen", listOf("https://cdn.example.net/old.mp4"), found)
        watcher.onPageShown()
        assertEquals(listOf("https://cdn.example.net/new.mp4"), found)
        // A page that changes its own address is still the same page.
        watcher.onPageShown()
        assertEquals(listOf("https://cdn.example.net/new.mp4"), found)
    }

    @Test
    fun aLinkToAFileDoesNotEndThePage() {
        openPage()
        ask("https://cdn.example.net/film.mp4", fromStart)
        watcher.onRequest("https://cdn.example.net/paper.zip", isPage = true, emptyMap(), page)
        watcher.onPageKept()
        assertEquals(listOf("https://cdn.example.net/film.mp4"), found)
    }

    @Test
    fun aPageThatIsOnlyAVideoCounts() {
        openPage("https://cdn.example.net/film.mp4")
        assertEquals(listOf("https://cdn.example.net/film.mp4"), found)
    }

    /** A player that is not ready yet has an empty address. For the WebView that is the address of the page. */
    @Test
    fun aPageIsNoVideoOfItself() {
        openPage()
        show(element(page), element("$page#"), element("$page#play", 640, 360))
        ask("$page#", fromStart)
        assertEquals(emptyList<String>(), found)
        show(element(page), element("https://cdn.example.net/get?id=7", 640, 360))
        assertEquals(listOf("https://cdn.example.net/get?id=7"), found)
    }

    /** The WebView shows a video without a page in a page of its own. */
    @Test
    fun aVideoBehindAnAddressWithoutAnEndingCounts() {
        val address = "https://cdn.example.net/get?id=7"
        openPage(address)
        show(element(address, 640, 360) + ("isFile" to true), from = address)
        assertEquals(listOf(address), found)
    }

    /** They only go the way of :source:social, which takes the address of the post. */
    @Test
    fun nothingIsTakenFromThePagesOfPlatformsWithAWayOfTheirOwn() {
        val watch = "https://m.youtube.com/post/1"
        openPage(watch)
        ask("https://rr1.googlevideo.com/videoplayback?id=1", fromStart, watch)
        ask("https://cdn.example.net/ad.mp4", fromStart, watch)
        show(element("https://cdn.example.net/ad.mp4"), from = watch)
        assertEquals(emptyList<String>(), found)
    }

    @Test
    fun aPostInsideAnotherPageIsOfferedAsAPost() {
        openPage()
        ask("https://www.youtube.com/embed/post/1")
        ask("https://www.youtube.com/s/player.js")
        ask("https://i.ytimg.com/a.jpg")
        assertEquals(listOf("youtube"), watcher.finds.value.map { (it as PageFind.Post).platform.id })
    }

    @Test
    fun theServerHearsWhichSiteShowedTheVideoAndNotWhichPage() {
        openPage()
        ask("https://cdn.example.net/film.mp4", fromStart + ("referer" to "https://player.example.com/embed/5?key=1"))
        show(element("https://cdn.example.net/film.mp4", 640, 360))
        assertEquals("https://player.example.com/", (watcher.finds.value.single() as PageFind.Media).referer)
        val http = checkNotNull(com.ta7weel.source.api.Link.parse("http://cdn.example.net/a.mp4"))
        assertNull("Nothing goes from an encrypted page to an open line", PageWatcher.refererFor(page, http))
        assertEquals("http://a.example.org:81/", PageWatcher.refererFor("http://a.example.org:81?q=1", http))
    }

    @Test
    fun theRulesAreTheSameAsForLinks() {
        fun judge(address: String) = rules.judge(address)
        assertEquals(PageRules.Verdict.Allowed, judge("https://duckduckgo.com/?q=a"))
        assertEquals(PageRules.Verdict.Allowed, judge("https://www.youtube.com/"))
        assertEquals(PageRules.Verdict.Allowed, judge("data:image/png;base64,AAAA"))
        listOf("https://www.facebook.com/tr?id=1", "https://old.reddit.com/r/a", "https://t.me/a").forEach {
            assertEquals(it, PageRules.Verdict.HandOff, judge(it))
        }
        listOf("http://192.168.1.1/", "http://localhost:8080/", "http://printer/", "file:///etc/hosts").forEach {
            assertEquals(it, PageRules.Verdict.Refused, judge(it))
        }
    }
}
