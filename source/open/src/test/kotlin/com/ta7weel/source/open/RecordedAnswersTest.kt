package com.ta7weel.source.open

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.source.api.Post
import com.ta7weel.source.open.Platforms.Companion.file
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** What the real platforms said on 2026-12-23. How the answers were shortened is in their README. */
@RunWith(AndroidJUnit4::class)
class RecordedAnswersTest {
    @get:Rule
    val platforms = Platforms()

    @Test
    fun mastodon() {
        platforms.answer("mastodon.social/api/v1/statuses/116839714185151652", file("recorded/mastodon.json"))
        val found = platforms.items("https://mastodon.social/@Mastodon/116839714185151652")
        val file = "https://files.mastodon.social/media_attachments/files/116/839/714/054/675/941"
        assertEquals("$file/original/3ae728d2fb7bb7f8.mp4", found.addresses.single())
        assertEquals("$file/small/3ae728d2fb7bb7f8.png", found.items.single().preview?.address)
        assertEquals("Mastodon (@Mastodon@mastodon.social)", found.post?.author)
    }

    @Test
    fun peerTube() {
        val video = "9c9de5e8-0a1e-484a-b099-e80766180a6d"
        platforms.answer("framatube.org/api/v1/videos/$video", file("recorded/peertube.json"))
        val found = platforms.items("https://framatube.org/w/$video")
        val files = "https://framatube.org/download/streaming-playlists/hls/videos/$video"
        assertEquals(listOf("$files-1080-fragmented.mp4", "$files-720-fragmented.mp4"), found.addresses)
        assertEquals("What is PeerTube? 1080p.mp4" to 16_815_344L, found.items[0].let { it.name to it.size })
        assertEquals(Post("What is PeerTube?", "Framasoft", "Attribution - Share Alike"), found.post)
    }

    @Test
    fun bluesky() {
        val api = "public.api.bsky.app/xrpc"
        platforms.answer("$api/com.atproto.identity.resolveHandle", """{"did":"did:plc:z72i7hdynmk6r22z27h6tvur"}""")
        platforms.answer("$api/app.bsky.feed.getPosts", file("recorded/bluesky.json"))
        val found = platforms.items("https://bsky.app/profile/bsky.app/post/3n4xmoj7k2c26")
        val start = "https://cdn.bsky.app/img/feed_fullsize/plain/did:plc:z72i7hdynmk6r22z27h6tvur/"
        assertTrue(found.addresses.single(), found.addresses.single().startsWith(start))
        assertEquals("Bluesky (@bsky.app)", found.post?.author)
    }

    /** Its author is only a picture, and its addresses carry marks for the statistics of Commons. */
    @Test
    fun wikimediaCommons() {
        platforms.answer("commons.wikimedia.org/w/api.php", file("recorded/commons.json"))
        val found = platforms.items("https://commons.wikimedia.org/wiki/File:Example.jpg")
        val address = "https://upload.wikimedia.org/wikipedia/commons/a/a9/Example.jpg"
        assertEquals(address, found.addresses.single())
        assertEquals(address, found.items.single().preview?.address)
        assertEquals("Example.jpg" to 9_022L, found.items.single().let { it.name to it.size })
        assertEquals(Post("Example", null, "Public domain"), found.post)
    }

    @Test
    fun internetArchive() {
        platforms.answer("archive.org/metadata/principleofrelat00eins", file("recorded/archive.json"))
        val found = platforms.items("https://archive.org/details/principleofrelat00eins")
        assertTrue(found.names.toString(), "principleofrelat00eins.pdf" in found.names)
        assertEquals("The principle of relativity; original papers", found.post?.title)
        val authors = "Einstein, Albert, 1879-1955; Minkowski, H. (Hermann), 1864-1909; " +
            "Saha, Meghnad, 1893-1956; Bose, Satyendranath, 1894-1974"
        assertEquals(authors, found.post?.author)
        assertNull(found.post?.licence)
    }

    @Test
    fun podcast() {
        val path = "/feeds/podcast/videos.xml"
        platforms.answer("framatube.org$path", file("recorded/podcast.xml"))
        val found = platforms.items(platforms.origin("framatube.org") + "$path?videoChannelId=2215")
        assertEquals(
            listOf("What is the Fediverse?.m4a", "Les coulisses de PeerTube (PeerTube, backstage).mp4"),
            found.names
        )
        assertEquals(listOf(3_141_179L, 43_101_983L), found.items.map { it.size })
        assertEquals("A propos de PeerTube" to "Framatube", found.post?.let { it.title to it.author })
    }
}
