package com.ta7weel.feature.intake.browser

import com.ta7weel.source.api.Link
import okhttp3.HttpUrl

/** Where the text in the field of the browser leads. */
internal object AddressField {
    private val nameOfSite = Regex("[^\\s/?#]+\\.[\\p{L}][\\p{L}\\p{M}-]+(:\\d+)?([/?#]\\S*)?")

    /** Null for an empty field. Whatever does not look like an address is searched for. */
    fun read(text: String): String? {
        val typed = text.trim()
        if (typed.isEmpty()) return null
        Link.parse(typed)?.let { return it.address }
        // Typed without the beginning, and then the encrypted way is tried.
        if (nameOfSite.matches(typed)) Link.parse("https://$typed")?.let { return it.address }
        return search(typed)
    }

    /** The ordinary page for everyone. Nothing is added to the address, and nothing is changed on the page. */
    private fun search(words: String) = HttpUrl.Builder().scheme("https").host("duckduckgo.com").addPathSegment("")
        .addQueryParameter("q", words.take(MAX_WORDS)).build().toString()

    private const val MAX_WORDS = 500
}
