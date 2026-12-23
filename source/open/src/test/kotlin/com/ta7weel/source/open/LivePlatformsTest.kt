package com.ta7weel.source.open

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.network.WebClient
import com.ta7weel.core.network.WebProblem
import com.ta7weel.source.api.Link
import com.ta7weel.source.api.LinkClassifier
import com.ta7weel.source.api.LinkGuard
import com.ta7weel.source.api.OpenSources
import com.ta7weel.source.api.PostProblem
import com.ta7weel.source.api.Resolution
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Asks the real platforms, to notice when one of them changes. Only `.github/workflows/platforms.yml` runs it, with
 * `./gradlew :source:open:testDebugUnitTest -PlivePlatforms`. In every other build it is left out.
 *
 * Nothing is downloaded except the first bytes of one file each.
 */
@RunWith(AndroidJUnit4::class)
class LivePlatformsTest {
    private val classifier = LinkClassifier.load(ApplicationProvider.getApplicationContext<Context>())
    private val web = WebClient(LinkGuard { classifier }, "check")
    private val open = OpenWeb(web)
    private val sources = OpenSources({ classifier }, OpenPlatforms.resolvers(open) { classifier })

    /** A server can be down for a moment. That is no reason to call anyone. */
    private fun <T> patiently(ask: suspend () -> T): T = runBlocking {
        repeat(TRIES - 1) {
            try {
                return@runBlocking ask()
            } catch (e: WebProblem) {
                if (!e.canRetry) throw e
                delay(20.seconds)
            }
        }
        ask()
    }

    private fun resolve(address: String): Resolution {
        val link = checkNotNull(Link.parse(address)) { address }
        val match = sources.find(link)
        assertTrue("$address gives $match", match is OpenSources.Match.On)
        return patiently { (match as OpenSources.Match.On).source.resolve(link) }
    }

    private fun json(address: String): JSONObject = patiently { open.json(address.toHttpUrl()) }

    /** The file has to be there, and to be a file. */
    private fun check(address: String, hasLicence: Boolean = false) {
        val found = resolve(address)
        assertTrue("$address gives $found", found is Resolution.Items)
        found as Resolution.Items
        assertNotNull("The author of $address", found.post?.author)
        if (hasLicence) assertNotNull("The licence of $address", found.post?.licence)
        val file = found.items.first().link
        val request = Request.Builder().url(file.address).header("Range", "bytes=0-99").build()
        val (code, type) = patiently {
            web.open(request, allowHttp = false) { it.code to it.header("Content-Type").orEmpty() }
        }
        assertTrue("$code for ${file.address}", code == 200 || code == 206)
        assertTrue("$type for ${file.address}", !type.startsWith("text/html"))
    }

    /** The newest post with media of Mastodon's own account. Single posts can be deleted at any time. */
    @Test
    fun mastodon() {
        val api = "https://mastodon.social/api/v1/accounts"
        val account = json("$api/lookup?acct=Mastodon").getString("id")
        val posts = patiently {
            open.read("$api/$account/statuses?only_media=true&exclude_reblogs=true".toHttpUrl(), "*/*", false) {
                JSONObject("{\"posts\":${it.readBytes().decodeToString()}}")
            }
        }
        val number = posts.objects("posts").first().getString("id")
        check("https://mastodon.social/@Mastodon/$number")
        assertEquals(Resolution.Refused(PostProblem.Gone), resolve("https://mastodon.social/@Mastodon/1000000000"))
    }

    /** The video that explains PeerTube, on the server of the people who make it. */
    @Test
    fun peerTube() = check("https://framatube.org/w/9c9de5e8-0a1e-484a-b099-e80766180a6d")

    @Test
    fun bluesky() {
        val feed = "https://public.api.bsky.app/xrpc/app.bsky.feed.getAuthorFeed?actor=bsky.app&filter=posts_with_media"
        val key = json(feed).objects("feed").first { it.isNull("reason") }
            .getJSONObject("post").getString("uri").substringAfterLast('/')
        check("https://bsky.app/profile/bsky.app/post/$key")
        assertEquals(Resolution.Refused(PostProblem.Gone), resolve("https://bsky.app/profile/bsky.app/post/1"))
    }

    @Test
    fun wikimediaCommons() = check("https://commons.wikimedia.org/wiki/File:Example.jpg", hasLicence = true)

    /** The example in the Archive's own documentation. */
    @Test
    fun internetArchive() = check("https://archive.org/details/principleofrelat00eins")

    @Test
    fun podcasts() = check("https://feeds.npr.org/510289/podcast.xml")

    private companion object {
        const val TRIES = 3
    }
}
