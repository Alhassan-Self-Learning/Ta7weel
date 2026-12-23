package com.ta7weel.source.open

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.network.WebProblem
import com.ta7weel.source.api.OpenSources
import com.ta7weel.source.api.Post
import com.ta7weel.source.api.PostProblem
import com.ta7weel.source.api.Resolution
import com.ta7weel.source.open.Platforms.Companion.file
import java.time.Instant
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** What all platforms have in common. */
@RunWith(AndroidJUnit4::class)
class OpenPlatformsTest {
    @get:Rule
    val platforms = Platforms()

    @Test
    fun everyKindOfAddressFindsItsPlatform() {
        mapOf(
            "https://mastodon.social/@salma/103254962155278888" to "mastodon",
            "https://mastodon.social/@noor@other.example/1032" to "mastodon",
            "https://mastodon.social/@salma/1032/embed" to "mastodon",
            "https://social.example.org/users/salma/statuses/1032" to "mastodon",
            "https://social.example.org/web/statuses/1032" to "mastodon",
            "https://social.example.org/deck/@salma/1032" to "mastodon",
            "https://framatube.org/w/kkGMgK9ZtnKfYAgnEtQxbv" to "peertube",
            "https://framatube.org/w/kkGMgK9ZtnKfYAgnEtQxbv;threadId=12?start=3s" to "peertube",
            "https://tube.example.org/videos/watch/9c9de5e8-0a1e-484a-b099-e80766180a6d" to "peertube",
            "https://tube.example.org/videos/embed/9c9de5e8-0a1e-484a-b099-e80766180a6d" to "peertube",
            "https://framatube.org/static/web-videos/a-480.mp4" to "peertube",
            "https://bsky.app/profile/noor.example.com/post/3kabc" to "bluesky",
            "https://bsky.app/profile/did:plc:abc/post/3kabc/photo/1" to "bluesky",
            "https://commons.wikimedia.org/wiki/File:Nizwa_Fort.jpg" to "wikimedia-commons",
            "https://commons.m.wikimedia.org/wiki/File:Nizwa_Fort.jpg" to "wikimedia-commons",
            "https://commons.wikimedia.org/w/index.php?title=File:A.png&uselang=ar" to "wikimedia-commons",
            "https://commons.wikimedia.org/wiki/Nizwa#/media/File:Nizwa_Fort.jpg" to "wikimedia-commons",
            "https://archive.org/details/old-film" to "internet-archive",
            "https://archive.org/download/old-film/reel/Old%20Film.mpeg" to "internet-archive",
            "https://feeds.example.org/voices" to "podcasts",
            "https://example.org/show/feed/" to "podcasts",
            "https://example.org/show.rss" to "podcasts",
            "https://example.org/?feed=podcast" to "podcasts"
        ).forEach { (address, id) -> assertEquals(address, id, platforms.find(address)?.platform?.id) }
        assertTrue(platforms.asked.isEmpty())
    }

    @Test
    fun everythingElseIsNoPost() {
        listOf(
            "https://example.org/a.mp4",
            "https://feeds.example.org/episode.mp3",
            "https://files.mastodon.social/media_attachments/files/1/original/a.png",
            "https://mastodon.social/@salma",
            "https://example.org/@salma/a-story-1032",
            "https://bsky.app/profile/noor.example.com",
            "https://archive.org/about/",
            "https://commons.wikimedia.org/wiki/Main_Page"
        ).forEach { assertNull(it, platforms.find(it)) }
    }

    /** The shape of an address is never a way around the list. */
    @Test
    fun restrictedAndPrivatePlacesAreNeverAsked() {
        listOf(
            "https://www.tiktok.com/@salma/1032",
            "https://www.threads.com/@salma/1032",
            "https://x.com/users/salma/statuses/1032",
            "https://www.youtube.com/feed",
            "https://www.reddit.com/r/oman/.rss",
            "http://192.168.1.1/@salma/1032",
            "http://nas.local/feed"
        ).forEach { assertNull(it, platforms.find(it)) }
    }

    /** One word in `platforms.json` is all it takes. The others go on as before. */
    @Test
    fun eachPlatformCanBeSwitchedOff() {
        val posts = mapOf(
            "mastodon" to "https://mastodon.social/@salma/1032",
            "peertube" to "https://framatube.org/w/kkGMgK9ZtnKfYAgnEtQxbv",
            "bluesky" to "https://bsky.app/profile/noor.example.com/post/3kabc",
            "wikimedia-commons" to "https://commons.wikimedia.org/wiki/File:A.jpg",
            "internet-archive" to "https://archive.org/details/old-film",
            "podcasts" to "https://feeds.example.org/voices"
        )
        posts.keys.forEach { off ->
            platforms.switchOff(off)
            posts.forEach { (id, address) ->
                val match = checkNotNull(platforms.find(address)) { address }
                assertEquals(id, match.platform.id)
                assertEquals("$id without $off", id == off, match is OpenSources.Match.Off)
            }
        }
        platforms.switchOff("bluesky")
        val profile = platforms.find("https://bsky.app/profile/noor.example.com")
        assertTrue("Not even as a plain page", profile is OpenSources.Match.Off)
        platforms.switchOff("mastodon")
        val elsewhere = platforms.find("https://social.example.org/users/salma/statuses/1032")
        assertTrue("On any server", elsewhere is OpenSources.Match.Off)
        assertTrue(platforms.asked.isEmpty())
    }

    @Test
    fun deletedAndPrivatePostsAreRefusedEverywhere() {
        mapOf(
            "https://mastodon.social/@salma/1032" to "mastodon.social/api/v1/statuses/1032",
            "https://framatube.org/w/kkGMgK9ZtnKfYAgnEtQxbv" to "framatube.org/api/v1/videos/kkGMgK9ZtnKfYAgnEtQxbv",
            "https://bsky.app/profile/did:plc:abc/post/1" to "public.api.bsky.app/xrpc/app.bsky.feed.getPosts",
            "https://commons.wikimedia.org/wiki/File:A.jpg" to "commons.wikimedia.org/w/api.php",
            "https://archive.org/details/old-film" to "archive.org/metadata/old-film"
        ).forEach { (address, place) ->
            listOf(404 to PostProblem.Gone, 410 to PostProblem.Gone, 451 to PostProblem.Gone)
                .plus(listOf(401 to PostProblem.Private, 403 to PostProblem.Private))
                .forEach { (status, problem) ->
                    platforms.answer(place, "{}", status)
                    assertEquals("$address $status", Resolution.Refused(problem), platforms.resolve(address))
                }
            assertEquals(address, setOf(place), platforms.asked.toSet())
            platforms.asked.clear()
        }
    }

    @Test
    fun aServerThatWantsABreakGetsOne() {
        val post = "https://mastodon.social/@salma/1032"
        val place = "mastodon.social/api/v1/statuses/1032"
        platforms.answer(place, "{}", 429, "Retry-After" to "120")
        assertEquals(Resolution.Refused(PostProblem.Busy, 2.minutes), platforms.resolve(post))
        platforms.answer(place, file("mastodon-post.json"))
        platforms.time += 90_000
        assertEquals(Resolution.Refused(PostProblem.Busy, 30.seconds), platforms.resolve(post))
        assertEquals("Not asked again in the meantime", 1, platforms.asked.size)
        platforms.time += 30_000
        assertEquals(4, platforms.items(post).items.size)
    }

    @Test
    fun theOtherWaysToAskForABreakAreUnderstood() {
        val place = "public.api.bsky.app/xrpc/app.bsky.feed.getPosts"
        fun check(wait: Duration, name: String, value: String) {
            platforms.answer(place, "{}", 429, name to value)
            val answer = platforms.resolve("https://bsky.app/profile/did:plc:abc/post/1")
            assertEquals(Resolution.Refused(PostProblem.Busy, wait), answer)
            platforms.time += 3_600_000
        }
        check(3.minutes, "RateLimit-Reset", "${platforms.time / 1000 + 180}")
        check(4.minutes, "X-RateLimit-Reset", Instant.ofEpochMilli(platforms.time + 240_000).toString())
        check(1.minutes, "X-RateLimit-Reset", "soon")
    }

    @Test
    fun aBrokenServerIsNoAnswer() {
        val post = "https://archive.org/details/old-film"
        platforms.answer("archive.org/metadata/old-film", "", 503)
        assertTrue(assertThrows(WebProblem::class.java) { platforms.resolve(post) }.canRetry)
        listOf("<html>Sorry</html>", "[]", "").forEach {
            platforms.answer("archive.org/metadata/old-film", it)
            val problem = assertThrows(it, WebProblem::class.java) { platforms.resolve(post) }
            assertEquals(ErrorCode.ServerProblem, problem.code)
        }
    }

    @Test
    fun licencesHaveTheirUsualNames() {
        mapOf(
            "https://creativecommons.org/licenses/by-nc-sa/4.0/" to "CC BY-NC-SA 4.0",
            "http://creativecommons.org/publicdomain/zero/1.0/" to "CC0 1.0",
            "https://creativecommons.org/publicdomain/mark/1.0/deed.en" to "Public Domain Mark 1.0",
            "© 2026 Voices" to "© 2026 Voices",
            " " to null,
            null to null
        ).forEach { (text, name) -> assertEquals(name, PostText.licence(text)) }
    }

    @Test
    fun aPostWithoutMediaSaysSo() {
        val empty = """{"id":"1","visibility":"public","content":"<p>Good morning</p>","media_attachments":[]}"""
        platforms.answer("mastodon.social/api/v1/statuses/1", empty)
        assertEquals(Resolution.Refused(PostProblem.NoMedia), platforms.resolve("https://mastodon.social/@salma/1"))
        assertEquals(Post("a", null, null), Post("a", null, null, hasMore = false))
    }
}
