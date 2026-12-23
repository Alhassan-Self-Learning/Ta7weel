package com.ta7weel.source.open

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.source.api.PostProblem
import com.ta7weel.source.api.Resolution
import com.ta7weel.source.open.Platforms.Companion.file
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MastodonResolverTest {
    @get:Rule
    val platforms = Platforms()

    private val post = "https://mastodon.social/@salma/103254962155278888"
    private val place = "/api/v1/statuses/103254962155278888"

    @Test
    fun findsEveryFileOfAPost() {
        platforms.answer("mastodon.social$place", file("mastodon-post.json"))
        val found = platforms.items(post)
        val files = "https://files.mastodon.social/media_attachments/files"
        assertEquals(
            listOf(
                "$files/1/original/a.png",
                "$files/2/original/b.mp4",
                "$files/3/original/c.mp4",
                "https://photos.example.org/d.webp"
            ),
            found.addresses
        )
        val start = "Salma سلمى - Four pictures from the old souq & the harbour. #muscat…"
        assertEquals(listOf("$start 1.png", "$start 2.mp4", "$start 3.mp4", "$start 4.webp"), found.names)
        assertEquals("The gate of the souq", found.items[0].label)
        assertEquals("$files/1/small/a.png", found.items[0].preview?.address)
        val about = checkNotNull(found.post)
        assertEquals("Four pictures from the old souq & the harbour. #muscat Taken this morning", about.title)
        assertEquals("Salma سلمى (@salma@mastodon.social)" to null, about.author to about.licence)
        assertTrue(!found.onlyOne && found.items.all { it.isSuggested })
        assertEquals("One question is enough", listOf("mastodon.social$place"), platforms.asked)
    }

    /** What the author has covered stays covered until it is downloaded. */
    @Test
    fun aWarningIsRespected() {
        val covered = file("mastodon-post.json").replace("\"sensitive\": false", "\"sensitive\": true")
            .replace("\"spoiler_text\": \"\"", "\"spoiler_text\": \"Spiders\"")
        platforms.answer("mastodon.social$place", covered)
        val found = platforms.items(post)
        assertEquals("Spiders", found.post?.title)
        assertTrue(found.items.all { it.preview == null })
    }

    @Test
    fun aPostForFollowersIsPrivate() {
        platforms.answer("mastodon.social$place", file("mastodon-post.json").replace("\"public\"", "\"private\""))
        assertEquals(Resolution.Refused(PostProblem.Private), platforms.resolve(post))
    }

    @Test
    fun anUnknownServerIsAskedWhatItRuns() {
        platforms.runs("social.example.org", "mastodon")
        platforms.answer("social.example.org$place", file("mastodon-post.json"))
        val found = platforms.items("https://social.example.org/@salma/103254962155278888")
        assertEquals("Salma سلمى (@salma@social.example.org)", found.post?.author)
    }

    /** It can still be the address of a file, so the user gets the usual question. */
    @Test
    fun anotherSiteWithSuchAnAddressIsNotMastodon() {
        val address = "https://blog.example.org/@salma/1032"
        assertEquals(Resolution.NotHere, platforms.resolve(address))
        platforms.answer("blog.example.org/.well-known/nodeinfo", "<html>Welcome</html>")
        assertEquals(Resolution.NotHere, platforms.resolve(address))
        platforms.runs("blog.example.org", "wordpress")
        assertEquals(Resolution.NotHere, platforms.resolve(address))
        assertNull(platforms.asked.find { "/api/" in it })
    }

    /** One server must not make Ta7weel ask another one. */
    @Test
    fun aServerOnlySpeaksForItself() {
        val list = file("nodeinfo-list.json").replace("{origin}", platforms.origin("elsewhere.example.org"))
        platforms.answer("social.example.org/.well-known/nodeinfo", list)
        assertEquals(Resolution.NotHere, platforms.resolve("https://social.example.org/@salma/1032"))
        assertEquals(listOf("social.example.org/.well-known/nodeinfo"), platforms.asked)
    }
}
