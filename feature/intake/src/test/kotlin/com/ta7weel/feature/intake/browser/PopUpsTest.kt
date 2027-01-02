package com.ta7weel.feature.intake.browser

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.feature.intake.browser.PopUps.Answer
import okhttp3.OkHttp
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** What happens when a page wants a new window. */
@RunWith(AndroidJUnit4::class)
class PopUpsTest {
    /** In the app, this happens by itself at the start. */
    @Before
    fun loadPublicEndings() = OkHttp.initialize(ApplicationProvider.getApplicationContext())

    private val page = "https://www.example.org/watch/1"

    private fun judge(target: String, tapped: String? = null, isAd: Boolean = false, from: String? = page) =
        PopUps.judge(from, target, tapped, isAd)

    @Test
    fun aLinkThatWasTappedOpens() =
        assertEquals(Answer.Open, judge("https://other.example.net/a", tapped = "https://other.example.net/a"))

    @Test
    fun theSameSiteOpens() {
        assertEquals(Answer.Open, judge("https://www.example.org/watch/2"))
        assertEquals(Answer.Open, judge("https://video.example.org/watch/2"))
    }

    /** The usual trick: a tap on "play" also opens an advertisement. */
    @Test
    fun anythingElseIsAskedAbout() {
        assertEquals(Answer.Ask, judge("https://win.example.net/prize"))
        assertEquals(Answer.Ask, judge("https://win.example.net/prize", tapped = "https://www.example.org/watch/2"))
        assertEquals(Answer.Ask, judge("https://www.example.org/watch/2", from = null))
    }

    /** Two sites below the same public ending belong to different people. */
    @Test
    fun aPublicEndingIsNoSite() = assertEquals(Answer.Ask, judge("https://b.github.io/", from = "https://a.github.io/"))

    @Test
    fun knownAdvertisementsStayClosedEvenBehindALink() {
        assertEquals(Answer.Drop, judge("https://ads.example.net/a", tapped = "https://ads.example.net/a", isAd = true))
        assertEquals(Answer.Drop, judge("https://ads.example.net/a", isAd = true))
    }

    @Test
    fun whatIsNoWebAddressStaysClosed() {
        assertEquals(Answer.Drop, judge("market://details?id=a"))
        assertEquals(Answer.Drop, judge("about:blank"))
    }
}
