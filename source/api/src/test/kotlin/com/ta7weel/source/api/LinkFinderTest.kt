package com.ta7weel.source.api

import com.ta7weel.source.api.LinkFinder.Result
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkFinderTest {
    private fun assertFinds(expected: String, text: String) {
        val result = LinkFinder.find(text)
        assertEquals(text, expected, (result as? Result.Found)?.link?.address ?: result)
    }

    @Test
    fun findsTheLinkInsideASentence() {
        assertFinds("https://example.org/a.mp4", "https://example.org/a.mp4")
        assertFinds("https://example.org/a.mp4", "Look at this: https://example.org/a.mp4. It is great!")
        assertFinds("https://example.org/a", "Title\n\nhttps://example.org/a\nSent from my phone")
        assertFinds("https://example.org/a", "شاهد هذا الفيديو https://example.org/a، رائع جدًا")
        assertFinds("https://example.org/a", "(see https://example.org/a)")
        assertFinds("https://example.org/a_(b)", "Read https://example.org/a_(b).")
        assertFinds("https://example.org/a?x=1&y=2", "<https://example.org/a?x=1&y=2>")
        assertFinds("https://example.org/a", "\u200Fhttps://example.org/a\u200E")
    }

    @Test
    fun theFirstValidLinkWins() {
        assertFinds("https://b.org/2", "https://broken then https://b.org/2 and https://c.org/3")
        assertFinds("https://a.org/1", "www.z.org or https://a.org/1")
    }

    @Test
    fun understandsLinksTheWayPeopleTypeThem() {
        assertFinds("https://www.example.org", "go to www.example.org!")
        assertFinds("https://youtu.be/abc", " youtu.be/abc\n")
        assertEquals(Result.None, LinkFinder.find("notes.txt"))
        assertEquals(Result.None, LinkFinder.find("and/or"))
        assertEquals(Result.None, LinkFinder.find("ftp://example.org/a"))
    }

    @Test
    fun tellsABrokenAddressFromATextWithoutOne() {
        listOf("https://", "https://exa", "see http:/example", "https://user@example.org/", "www.", "https://1.2.3/a")
            .forEach { assertEquals(it, Result.Broken, LinkFinder.find(it)) }
        listOf("", "   ", "Good morning", "HTTP: the protocol", "a@example.org", "\uFFFF\u0000").forEach {
            assertEquals(it, Result.None, LinkFinder.find(it))
        }
    }

    @Test
    fun aHugeTextTakesNoTime() {
        val started = System.nanoTime()
        listOf("https://".repeat(200_000), "a.".repeat(500_000), "(".repeat(500_000), "https:/" + ")".repeat(500_000))
            .forEach { LinkFinder.find(it) }
        assertTrue("Took too long", System.nanoTime() - started < 5_000_000_000)
    }
}
