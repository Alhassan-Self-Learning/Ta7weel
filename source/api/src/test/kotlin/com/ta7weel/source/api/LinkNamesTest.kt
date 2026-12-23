package com.ta7weel.source.api

import org.junit.Assert.assertEquals
import org.junit.Test

class LinkNamesTest {
    @Test
    fun findsTheNameInTheAddress() {
        mapOf(
            "https://example.org/films/a.mp4?key=/b.mp3#c" to "a.mp4",
            "https://example.org/%D9%81%D9%8A%D9%84%D9%85%20%F0%9F%8E%AC.mp4" to "فيلم 🎬.mp4",
            "https://example.org/100%.mp4" to "100%.mp4",
            "https://example.org/%FF%FE.mp4" to "%FF%FE.mp4",
            "https://example.org/🎬.mp4" to "🎬.mp4",
            "https://example.org/a.mp4;jsessionid=1" to "a.mp4",
            "https://example.org/folder/" to "folder",
            "https://example.org/concert/master.m3u8" to "concert",
            "https://example.org/concert.m3u8" to "concert.m3u8",
            "https://example.org/index.m3u8" to "index.m3u8",
            "https://example.org/index.mp4" to "index.mp4",
            "https://example.org/" to "example.org",
            "https://example.org" to "example.org",
            "https://example.org?a=/b.mp4" to "example.org"
        ).forEach { (address, name) -> assertEquals(address, name, LinkNames.of(checkNotNull(Link.parse(address)))) }
    }
}
