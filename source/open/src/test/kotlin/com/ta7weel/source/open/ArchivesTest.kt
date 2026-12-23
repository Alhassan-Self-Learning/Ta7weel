package com.ta7weel.source.open

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.source.api.Post
import com.ta7weel.source.api.PostProblem
import com.ta7weel.source.api.Resolution
import com.ta7weel.source.open.Platforms.Companion.file
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Wikimedia Commons, the Internet Archive and podcast feeds. */
@RunWith(AndroidJUnit4::class)
class ArchivesTest {
    @get:Rule
    val platforms = Platforms()

    private val commons = "commons.wikimedia.org/w/api.php"
    private val fort = "https://commons.m.wikimedia.org/wiki/File:Nizwa_Fort.jpg"

    @Test
    fun aFileOnCommonsComesWithItsAuthorAndLicence() {
        platforms.answer(commons, file("commons-file.json"))
        val found = platforms.items(fort)
        assertEquals("https://upload.wikimedia.org/wikipedia/commons/a/a9/Nizwa_Fort.jpg", found.addresses.single())
        assertEquals("Nizwa Fort.jpg" to 5_400_123L, found.items.single().let { it.name to it.size })
        assertEquals(Post("Nizwa Fort", "Ann", "CC BY-SA 4.0"), found.post)
        assertTrue(platforms.addresses.single(), "titles=File%3ANizwa_Fort.jpg" in platforms.addresses.single())
    }

    @Test
    fun aFileThatIsNotOnCommonsIsGone() {
        val missing = """{"query":{"pages":[{"ns":6,"title":"File:Nizwa Fort.jpg","missing":true}]}}"""
        platforms.answer(commons, missing)
        assertEquals(Resolution.Refused(PostProblem.Gone), platforms.resolve(fort))
        platforms.answer(commons, """{"error":{"code":"ratelimited","info":"Slow down"}}""")
        assertEquals(Resolution.Refused(PostProblem.Busy), platforms.resolve(fort))
        val map = file("commons-file.json").replace("Fort.jpg", "Fort.djvu").replace("image/jpeg", "image/vnd.djvu")
        platforms.answer(commons, map)
        assertEquals(Resolution.Refused(PostProblem.NoMedia), platforms.resolve(fort))
    }

    private val item = file("archive-item.json")
    private val film = "https://archive.org/details/old-film"

    private fun archive(body: String) = platforms.answer("archive.org/metadata/old-film", body)

    @Test
    fun anItemOfTheArchiveShowsItsOriginalsFirst() {
        archive(item)
        val found = platforms.items(film)
        val start = platforms.origin("archive.org") + "/download/old-film"
        assertEquals(listOf("$start/reel/Old%20Film.mpeg", "$start/Old%20Film.mp4"), found.addresses)
        assertEquals(listOf("Old Film.mpeg", "Old Film.mp4"), found.names)
        assertEquals(700_000_000L to "Old film, whole reel", found.items[0].let { it.size to it.label })
        assertTrue("Nobody wants all of it unasked", found.items.none { it.isSuggested })
        val about = checkNotNull(found.post)
        assertEquals("An Old Film" to "First Studio; Second Studio", about.title to about.author)
    }

    @Test
    fun theAddressOfOneFileFindsThatFile() {
        archive(item)
        val found = platforms.items("https://archive.org/download/old-film/Old%20Film.mp4")
        assertEquals("Old Film.mp4" to true, found.items.single().let { it.name to it.isSuggested })
    }

    @Test
    fun whatTheArchiveKeepsBackIsRefused() {
        fun answer(body: String): Resolution {
            archive(body)
            return platforms.resolve(film)
        }
        assertEquals(Resolution.Refused(PostProblem.Gone), answer("{}"))
        assertEquals(Resolution.Refused(PostProblem.Gone), answer("""{"is_dark":true}"""))
        val lent = item.replace("\"mediatype\"", "\"access-restricted-item\": \"true\", \"mediatype\"")
        assertEquals(Resolution.Refused(PostProblem.Private), answer(lent))
        val off = Resolution.Refused(PostProblem.DownloadsOff)
        assertEquals(off, answer(item.replace("\"prelinger\"", "\"stream_only\"")))
        assertEquals(off, answer(item.replace("\"created\"", "\"nodownload\": true, \"created\"")))
        assertEquals(off, answer(item.replace(mark, "}").replace("\"size\"", "\"private\": \"true\", \"size\"")))
    }

    /** The one file that has the mark already. */
    private val mark = ", \"private\": \"true\"}"

    private val feed = "https://feeds.example.org/voices"

    /** A feed is asked under its own address, so here it is the one of the test server. */
    private fun feed(body: String, path: String = "/voices"): Resolution {
        platforms.answer("feeds.example.org$path", body, headers = arrayOf("Content-Type" to "text/xml"))
        return platforms.resolve(platforms.origin("feeds.example.org") + path)
    }

    @Test
    fun aPodcastShowsItsEpisodes() {
        val found = feed(file("podcast.xml")) as Resolution.Items
        assertEquals(listOf("Episode 2: The sea.mp3", "Episode 1.m4a"), found.names)
        assertEquals(
            listOf("https://cdn.example.org/2.mp3?source=feed", "http://cdn.example.org/episode/1"),
            found.addresses
        )
        assertEquals(listOf(24_000_000L, null), found.items.map { it.size })
        assertEquals(Post("أصوات & Voices", "Radio Example", "cc-by-4.0"), found.post)
        assertTrue(found.items.none { it.isSuggested })
        assertEquals("podcasts", platforms.find(feed)?.platform?.id)
    }

    @Test
    fun anAtomFeedWorksToo() {
        val found = feed(file("atom.xml")) as Resolution.Items
        assertEquals("First talk.mp4" to true, found.items.single().let { it.name to it.isSuggested })
        assertEquals(Post("Talks", "Club", "CC BY-NC 4.0"), found.post)
    }

    @Test
    fun otherPagesAreNoFeed() {
        listOf("<html><body>Hello</body></html>", "<!DOCTYPE html><html></html>", "{}", "", "<urlset/>").forEach {
            assertEquals(it, Resolution.NotHere, feed(it))
        }
        assertEquals(Resolution.Refused(PostProblem.NoMedia), feed("<rss><channel><title>A</title></channel></rss>"))
    }

    @Test
    fun aLongFeedIsCutAndABrokenOneIsReadAsFarAsItGoes() {
        val episode = "<item><title>E</title><enclosure url=\"https://example.org/a.mp3\"/></item>"
        val long = feed("<rss><channel>${episode.repeat(5_000)}</channel></rss>") as Resolution.Items
        assertEquals(MAX_ITEMS to true, long.items.size to long.post?.hasMore)
        val broken = feed("<rss><channel>$episode<item><title>B & C</wrong>") as Resolution.Items
        assertEquals(1, broken.items.size)
    }

    /** A file that declares its own entities can grow without end, or read files of the phone. */
    @Test
    fun entitiesOfTheFeedAreNotResolved() {
        val hostile = """<!DOCTYPE rss [<!ENTITY a SYSTEM "file:///etc/hosts"><!ENTITY b "&a;&a;">]>
            <rss><channel><title>T &b; &a;</title>
            <item><title>E</title><enclosure url="https://example.org/a.mp3"/></item></channel></rss>"""
        val title = (feed(hostile) as? Resolution.Items)?.post?.title.orEmpty()
        assertTrue(title, "localhost" !in title)
    }
}
