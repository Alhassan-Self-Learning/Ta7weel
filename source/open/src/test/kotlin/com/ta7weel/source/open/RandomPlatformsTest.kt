package com.ta7weel.source.open

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.network.WebProblem
import com.ta7weel.testing.RandomInputs
import com.ta7weel.testing.RandomTexts
import com.ta7weel.testing.RandomTexts.pick
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Anyone can run a server for these platforms, so its answers can be anything. They end as a result or a problem. */
@RunWith(AndroidJUnit4::class)
class RandomPlatformsTest {
    /** What is asked, where the server answers it, and what it says when it is honest. */
    private class Question(val link: String, val place: String, val answer: String)

    private val questions = listOf(
        Question(
            "https://mastodon.social/@Mastodon/116839714185151652",
            "mastodon.social/api/v1/statuses/116839714185151652",
            Platforms.file("recorded/mastodon.json")
        ),
        Question(
            "https://framatube.org/w/$VIDEO",
            "framatube.org/api/v1/videos/$VIDEO",
            Platforms.file("peertube-split.json")
        ),
        Question(
            "https://framatube.org/w/$VIDEO",
            "framatube.org/api/v1/videos/$VIDEO",
            Platforms.file("recorded/peertube.json")
        ),
        Question(
            "https://bsky.app/profile/did:plc:z72i7hdynmk6r22z27h6tvur/post/3n4xmoj7k2c26",
            "public.api.bsky.app/xrpc/app.bsky.feed.getPosts",
            Platforms.file("recorded/bluesky.json")
        ),
        Question(
            "https://commons.wikimedia.org/wiki/File:Example.jpg",
            "commons.wikimedia.org/w/api.php",
            Platforms.file("recorded/commons.json")
        ),
        Question(
            "https://archive.org/details/principleofrelat00eins",
            "archive.org/metadata/principleofrelat00eins",
            Platforms.file("recorded/archive.json")
        )
    )

    private val open = ConcurrentLinkedQueue<Platforms>()

    private fun platforms() = Platforms().apply { before() }.also(open::add)

    @Test
    fun everyAnswerHasAnEnd() = try {
        RandomInputs.tryAll("Answers of platforms", usual = 600, share = 100) {
            val platforms = platforms()
            val check = { random: Random ->
                val question = random.pick(questions)
                platforms.answer(question.place, changed(question.answer, random))
                try {
                    platforms.resolve(question.link)
                } catch (e: WebProblem) {
                    assertTrue(e.message.orEmpty().isNotEmpty())
                }
                Unit
            }
            check
        }
    } finally {
        open.forEach { it.after() }
    }

    /** Values of one place show up in another, so numbers stand where texts belong. */
    private fun changed(json: String, random: Random): String {
        val values = value.findAll(json).toList()
        var text = json
        repeat(random.nextInt(1, 4)) {
            val old = random.pick(values)
            val new = if (random.nextBoolean()) random.pick(values).groupValues[1] else random.pick(strange)
            text = text.replace(old.value, ":$new" + old.value.last())
        }
        return if (random.nextInt(4) == 0) RandomTexts.changed(text, random, 4) else text
    }

    @Test
    fun everyFeedHasAnEnd() {
        val feeds = listOf("podcast.xml", "atom.xml", "recorded/podcast.xml").map { Platforms.file(it) }
        RandomInputs.tryAll("Feeds", usual = 2_000, share = 10) {
            val check = { random: Random ->
                FeedReader.read(RandomTexts.changed(random.pick(feeds), random, 8).byteInputStream())
                Unit
            }
            check
        }
    }

    /** Android's reader calls itself for each bracket. Once, a server could close the app with this. */
    @Test
    fun anAnswerThatIsNestedTooDeeplyIsAProblem() {
        val platforms = platforms()
        try {
            val question = questions.first()
            platforms.answer(question.place, "{\"a\":" + "[".repeat(2_000_000))
            val problem = assertThrows(WebProblem::class.java) { platforms.resolve(question.link) }
            assertEquals("Not the documented answer", problem.message)
        } finally {
            platforms.after()
        }
    }

    private companion object {
        const val VIDEO = "9c9de5e8-0a1e-484a-b099-e80766180a6d"
        val value = Regex(":\\s*(\"(?:[^\"\\\\]|\\\\.)*\"|-?[0-9.]+|true|false|null|\\{}|\\[])\\s*[,}\\]]")
        val strange = listOf(
            "null", "{}", "[]", "[[]]", "[null]", "0", "-1", "1e999", "99999999999999999999", "true", "\"\"",
            "\"\\u0000\"",
            "\"\\ud83d\"", "\"https://youtube.com/watch\"", "\"http://127.0.0.1/a\"", "\"https://xn--fb.com/a.mp4\"",
            "\"https://\"", "\"file:///data/a\"", "\"../..\"", "\"<b>\"", "\"&#x110000;\"", "{\"id\":{}}",
            "{\"id\":\"1\"}"
        )
    }
}
