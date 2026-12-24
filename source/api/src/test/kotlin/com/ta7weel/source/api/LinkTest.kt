package com.ta7weel.source.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkTest {
    private fun host(text: String) = Link.parse(text)?.host

    @Test
    fun readsTheHostOneWay() {
        assertEquals("example.org", host("https://example.org/a.mp4"))
        assertEquals("example.org", host("HTTPS://EXAMPLE.org:443?x=https://other.org/"))
        assertEquals("example.org", host("https://example.org.#top"))
        assertEquals("xn--mgbh0fb.example", host("https://مثال.example/ملف.mp4"))
        // Full-width letters and dots end up at the same site as the plain ones.
        assertEquals("youtube.com", host("https://ｙｏｕｔｕｂｅ。com/watch"))
        // The old rules for names made another site out of this one: strasse.de.
        assertEquals("xn--strae-oqa.de", host("https://straße.de/"))
        assertEquals("93.184.216.34", host("http://93.184.216.34/a.mp4"))
    }

    @Test
    fun keepsTheRestOfTheAddressAsItWas() {
        val link = checkNotNull(Link.parse("HTTP://Example.ORG:8080/A%20b.MP4?Sig=aB%2F=#T"))
        assertEquals("http://example.org:8080/A%20b.MP4?Sig=aB%2F=#T", link.address)
        assertFalse(link.isSecure)
        assertTrue(checkNotNull(Link.parse("https://example.org")).isSecure)
    }

    @Test
    fun refusesWhatIsNotACompleteWebAddress() {
        listOf(
            "", "https://", "https:///a.mp4", "https:/example.org", "example.org/a.mp4", "https://example",
            "https://exam ple.org", "https://.org", "https://a..org", "https://-a.org", "https://example.org:0",
            "https://example.org:99999", "https://example.org:80a", "https://example.org:", "ftp://example.org/a",
            "file:///data/data/com.ta7weel.app/databases/history.db", "content://media/1", "javascript:alert(1)",
            "intent://example.org#Intent;end", "https://example.org/\u0000", "https://" + "a".repeat(64) + ".org",
            "https://example.org/" + "a".repeat(Link.MAX_LENGTH)
        ).forEach { assertNull(it, Link.parse(it)) }
    }

    /** Programs disagree about the host of these, so one could check one site and open another. */
    @Test
    fun refusesAddressesWithTwoReadings() {
        listOf(
            "https://youtube.com@example.org/", "https://user:password@example.org/",
            "https://example.org\\@youtube.com", "https://example.org\\.youtube.com/", "https://%79outube.com/",
            "https://[::1]/", "https://2130706433/",
            "https://0x7f.0.0.1/", "https://127.1/", "https://0177.0.0.1/", "https://1.2.3.256/", "https://1.2.3.4.5/",
            "https://example.org／youtube.com"
        ).forEach { assertNull(it, Link.parse(it)) }
    }

    /** Each of these once was a link that OkHttp then refused with an error, which closed the app. */
    @Test
    fun refusesWhatOkHttpCannotRead() {
        listOf("https://xn--fb.com/", "https://xn--_-jv3s.la/", "http\u017F://example.org/")
            .forEach { assertNull(it, Link.parse(it)) }
    }
}
