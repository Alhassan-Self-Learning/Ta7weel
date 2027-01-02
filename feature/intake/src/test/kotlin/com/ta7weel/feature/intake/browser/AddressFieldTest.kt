package com.ta7weel.feature.intake.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AddressFieldTest {
    @Test
    fun addressesAreOpened() {
        mapOf(
            "https://example.org/a b".substringBefore(' ') to "https://example.org/a",
            " http://example.org " to "http://example.org",
            "example.org" to "https://example.org",
            "www.example.org/films?id=1" to "https://www.example.org/films?id=1",
            "example.org:8443/a" to "https://example.org:8443/a"
        ).forEach { (typed, address) -> assertEquals(typed, address, AddressField.read(typed)) }
    }

    @Test
    fun wordsAreSearchedFor() {
        mapOf(
            "funny cats" to "funny%20cats",
            "قلعة نزوى" to "%D9%82%D9%84%D8%B9%D8%A9%20%D9%86%D8%B2%D9%88%D9%89",
            "3.14" to "3.14",
            "a&b=c#d" to "a%26b%3Dc%23d",
            "what is example.org" to "what%20is%20example.org",
            "javascript:alert(1)" to "javascript%3Aalert%281%29",
            "file:///etc/hosts" to "file%3A%2F%2F%2Fetc%2Fhosts"
        ).forEach { (typed, query) ->
            assertEquals(typed, "https://duckduckgo.com/?q=$query", AddressField.read(typed))
        }
        assertNull(AddressField.read("  "))
    }
}
