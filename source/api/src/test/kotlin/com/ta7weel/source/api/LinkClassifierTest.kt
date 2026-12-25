package com.ta7weel.source.api

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Runs with the list that is in the app. */
@RunWith(AndroidJUnit4::class)
class LinkClassifierTest {
    private val classifier = LinkClassifier.load(ApplicationProvider.getApplicationContext<Context>())

    private fun route(link: String) = classifier.classify(checkNotNull(Link.parse(link)) { link })

    private fun platform(link: String) = when (val route = route(link)) {
        is LinkRoute.HandOff -> "handoff ${route.platform.id}"
        is LinkRoute.Open -> "open ${route.platform.id}"
        else -> route.toString()
    }

    /** One link of every kind that the official apps share, and the servers their media comes from. */
    @Test
    fun restrictedPlatformsAreHandedOff() {
        mapOf(
            "https://www.threads.com/@user/post/abc" to "threads",
            "https://www.facebook.com/share/v/abc/" to "facebook",
            "https://fb.watch/abc/" to "facebook",
            "https://www.snapchat.com/spotlight/abc" to "snapchat",
            "https://t.snapchat.com/abc" to "snapchat",
            "https://www.reddit.com/r/a/s/abc" to "reddit",
            "https://v.redd.it/abc" to "reddit",
            "https://i.redd.it/abc.jpg" to "reddit",
            "https://t.me/channel/1" to "telegram",
            "https://wa.me/123" to "whatsapp"
        ).forEach { (link, id) -> assertEquals(link, "handoff $id", platform(link)) }
    }

    /** See docs/decisions/0022. */
    @Test
    fun platformsWithPostsThatTa7weelCanLoadAreOpen() {
        mapOf(
            "https://www.youtube.com/watch?v=abc" to "youtube",
            "https://m.youtube.com/shorts/abc" to "youtube",
            "https://music.youtube.com/watch?v=abc" to "youtube",
            "https://youtu.be/abc?si=x" to "youtube",
            "https://rr3---sn-abc.googlevideo.com/videoplayback?x=1" to "youtube",
            "https://www.tiktok.com/@user/video/1" to "tiktok",
            "https://vm.tiktok.com/abc/" to "tiktok",
            "https://vt.tiktok.com/abc/" to "tiktok",
            "https://v16-webapp.tiktokcdn.com/a.mp4" to "tiktok",
            "https://www.instagram.com/reel/abc/" to "instagram",
            "https://scontent-lhr8-1.cdninstagram.com/a.mp4" to "instagram",
            "https://video.xx.fbcdn.net/a.mp4" to "instagram",
            "https://x.com/user/status/1" to "x",
            "https://twitter.com/user/status/1" to "x",
            "https://t.co/abc" to "x",
            "https://video.twimg.com/a.mp4" to "x",
            "http://YOUTUBE.com.:80/watch" to "youtube"
        ).forEach { (link, id) ->
            assertEquals(link, "open $id", platform(link))
            assertNotNull("$link still has the other way", (route(link) as LinkRoute.Open).platform.guide)
        }
    }

    @Test
    fun aSimilarNameIsNotThePlatform() {
        listOf(
            "https://notyoutube.com/",
            "https://youtube.com.example.org/",
            "https://example.org/youtube.com",
            "https://example.org/?u=https://youtube.com",
            "https://netflix.com/",
            "https://box.com/",
            "https://com.org/"
        ).forEach { assertEquals(it, LinkRoute.Direct, route(it)) }
    }

    @Test
    fun openPlatformsAndFilesHaveTheirOwnRoutes() {
        assertEquals("open bluesky", platform("https://bsky.app/profile/a/post/b"))
        assertEquals("open mastodon", platform("https://mastodon.social/@a/1"))
        assertEquals("open peertube", platform("https://framatube.org/w/abc"))
        assertEquals("open wikimedia-commons", platform("https://commons.wikimedia.org/wiki/File:A.jpg"))
        assertEquals("open internet-archive", platform("https://archive.org/details/a"))
        assertEquals(LinkRoute.Direct, route("https://upload.wikimedia.org/a.jpg"))
        assertEquals(LinkRoute.Direct, route("https://cdn.discordapp.com/attachments/1/2/a.mp4?ex=1"))
        assertEquals(LinkRoute.Direct, route("https://example.org/a.mp4"))
    }

    @Test
    fun theHomeNetworkIsNeverDirect() {
        listOf(
            "localhost", "localhost:8080", "127.0.0.1", "0.0.0.0", "10.0.0.1", "192.168.1.1", "172.16.0.1",
            "172.31.255.255", "169.254.169.254", "100.64.0.1", "224.0.0.1", "255.255.255.255", "nas.local",
            "router.lan", "a.localhost", "server.internal", "tv.home.arpa"
        ).forEach { assertEquals(it, LinkRoute.PrivateNetwork, route("http://$it/a.mp4")) }
        listOf("172.15.0.1", "172.32.0.1", "11.0.0.1", "192.169.1.1", "100.128.0.1", "8.8.8.8", "local.example.org")
            .forEach { assertEquals(it, LinkRoute.Direct, route("http://$it/a.mp4")) }
    }

    @Test
    fun theListNamesEveryPlatformInBothLanguages() {
        val route = route("https://youtube.com") as LinkRoute.Open
        assertEquals("YouTube", route.platform.name("en"))
        assertEquals("يوتيوب", route.platform.name("ar"))
    }

    @Test
    fun aMistakeInTheListIsFoundHere() {
        fun list(vararg entries: String) = """{"platforms":[${entries.joinToString()}]}"""
        fun entry(route: String, host: String) =
            """{"id":"a","name":{"en":"A","ar":"أ"},"route":"$route","hosts":["$host"]}"""
        assertThrows(IllegalArgumentException::class.java) { LinkClassifier.parse(list(entry("maybe", "a.org"))) }
        assertThrows(IllegalArgumentException::class.java) {
            LinkClassifier.parse(list(entry("open", "a.org"), entry("direct", "a.org")))
        }
        // Without a guide, the user would only hear that it does not work.
        assertThrows(IllegalArgumentException::class.java) { LinkClassifier.parse(list(entry("handoff", "a.org"))) }
    }

    /** A host that is not written the way [Link] writes it would never match, and nobody would notice. */
    @Test
    fun everyHostInTheListCanMatch() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val hosts = Regex("\"([^\" ]+\\.[^\" ]+)\"")
            .findAll(context.assets.open("platforms.json").use { it.readBytes().decodeToString() })
            .map { it.groupValues[1] }.toList()
        assertTrue(hosts.size > 50)
        hosts.forEach { assertEquals(it, Link.parse("https://$it")?.host) }
    }
}
