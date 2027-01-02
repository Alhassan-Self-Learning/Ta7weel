package com.ta7weel.feature.intake.browser

import com.ta7weel.source.api.Link
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** What happens when a page wants a new window. WebView has already refused those that nobody touched. */
internal object PopUps {
    enum class Answer {
        Open,

        /** It may be wanted, or the kind of window that a tap on "play" opens as well. */
        Ask,
        Drop
    }

    /** [tapped] is the link under the finger, if there was one. */
    fun judge(page: String?, target: String, tapped: String?, isAd: Boolean): Answer {
        val link = Link.parse(target)
        return when {
            link == null || isAd -> Answer.Drop
            tapped != null && Link.parse(tapped) == link -> Answer.Open
            page != null && site(page).let { it != null && it == site(target) } -> Answer.Open
            else -> Answer.Ask
        }
    }

    /** `example.co.uk` for everything below it. */
    private fun site(address: String): String? = address.toHttpUrlOrNull()?.let { it.topPrivateDomain() ?: it.host }
}
