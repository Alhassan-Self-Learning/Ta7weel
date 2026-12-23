package com.ta7weel.source.open

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.source.api.PostProblem
import com.ta7weel.source.api.Resolution
import com.ta7weel.source.open.Platforms.Companion.file
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BlueskyResolverTest {
    @get:Rule
    val platforms = Platforms()

    private val api = "public.api.bsky.app/xrpc"
    private val post = file("bluesky-post.json")
    private val address = "https://bsky.app/profile/noor.example.com/post/3kabc"
    private val pictures = post.substringAfter("\"embed\": ").substringBefore(",\n      \"indexedAt\"")

    private fun resolve(body: String): Resolution {
        platforms.answer("$api/com.atproto.identity.resolveHandle", """{"did":"did:plc:abc"}""")
        platforms.answer("$api/app.bsky.feed.getPosts", body)
        return platforms.resolve(address)
    }

    @Test
    fun findsThePictures() {
        val found = resolve(post) as Resolution.Items
        assertEquals("https://cdn.bsky.app/img/feed_fullsize/plain/did:plc:abc/bafkreia@jpeg", found.addresses[0])
        assertEquals("Noor - Two turtles at Ras al Jinz 1.jpg", found.names[0])
        assertEquals(listOf("A turtle on the beach", null), found.items.map { it.label })
        assertEquals("Noor (@noor.example.com)", found.post?.author)
        assertTrue(found.items.all { it.preview != null })
        val question = platforms.addresses.last()
        assertTrue(question, question.endsWith("getPosts?uris=at%3A%2F%2Fdid%3Aplc%3Aabc%2Fapp.bsky.feed.post%2F3kabc"))
    }

    @Test
    fun findsVideosGalleriesAndQuotesWithMedia() {
        val video = """{"${'$'}type":"app.bsky.embed.video#view","cid":"b","alt":"Waves",
            "playlist":"https://video.bsky.app/watch/did%3Aplc%3Aabc/b/playlist.m3u8"}"""
        val found = resolve(post.replace(pictures, video)) as Resolution.Items
        assertEquals("https://video.bsky.app/watch/did%3Aplc%3Aabc/b/playlist.m3u8", found.addresses.single())
        assertEquals("Noor - Two turtles at Ras al Jinz.mp4", found.names.single())

        val gallery = """{"${'$'}type":"app.bsky.embed.gallery#view","items":[
            {"${'$'}type":"app.bsky.embed.gallery#viewImage","fullsize":"https://cdn.bsky.app/a","thumbnail":"https://cdn.bsky.app/b","alt":""},
            {"${'$'}type":"app.bsky.embed.gallery#viewSomethingNew"}]}"""
        val quote = """{"${'$'}type":"app.bsky.embed.recordWithMedia#view","record":{},"media":$gallery}"""
        val quoting = resolve(post.replace(pictures, quote)) as Resolution.Items
        assertEquals(listOf("https://cdn.bsky.app/a"), quoting.addresses)

        // The pictures of the quoted post are somebody else's.
        val plain = """{"${'$'}type":"app.bsky.embed.record#view","record":{"embeds":[$pictures]}}"""
        assertEquals(Resolution.Refused(PostProblem.NoMedia), resolve(post.replace(pictures, plain)))
    }

    @Test
    fun aDeletedPostOrAccountIsGone() {
        assertEquals(Resolution.Refused(PostProblem.Gone), resolve("""{"posts":[]}"""))
        val unknown = """{"error":"InvalidRequest","message":"Unable to resolve handle"}"""
        platforms.answer("$api/com.atproto.identity.resolveHandle", unknown, 400)
        assertEquals(Resolution.Refused(PostProblem.Gone), platforms.resolve(address))
    }

    private fun label(value: String, more: String = "") =
        """"displayName": "Noor", "labels": [{"src":"did:plc:abc","val":"$value"$more}]"""

    @Test
    fun theWishesOfTheAuthorAreRespected() {
        fun labelled(value: String, more: String = "") =
            resolve(post.replace("\"displayName\": \"Noor\", \"labels\": []", label(value, more)))
        assertEquals(Resolution.Refused(PostProblem.Private), labelled("!no-unauthenticated"))
        assertEquals(Resolution.Refused(PostProblem.Gone), labelled("!takedown"))
        assertTrue(labelled("!no-unauthenticated", ",\"neg\":true") is Resolution.Items)
        assertTrue((labelled("porn") as Resolution.Items).items.all { it.preview == null })
    }
}
