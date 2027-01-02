package com.ta7weel.feature.intake.browser

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.source.api.Link
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Which requests of a page are advertisements, with a small list and with the real one. */
@RunWith(AndroidJUnit4::class)
class BlockedSitesTest {
    private val sites = BlockedSites.read(
        sequenceOf(
            "# A remark",
            "+ free.ads.example",
            "+ ads.example/player/",
            "+ partner.example news.example.org",
            "ads.example",
            "partner.example",
            "tracker.example.com"
        )
    )
    private val page = "https://www.example.org/story"

    private fun blocks(address: String, on: String? = page) = sites.blocks(link(address), on?.let(::link))

    private fun link(address: String) = checkNotNull(Link.parse(address)) { address }

    @Test
    fun aSiteIsBlockedWithEverythingBelowIt() {
        assertTrue(blocks("https://ads.example/banner.js"))
        assertTrue(blocks("https://a.b.ads.example/banner.js"))
        assertTrue(blocks("https://tracker.example.com/"))
    }

    @Test
    fun namesThatOnlyLookAlikeAreNotBlocked() {
        assertFalse(blocks("https://myads.example/banner.js"))
        assertFalse(blocks("https://ads.example.net/banner.js"))
        assertFalse(blocks("https://example.com/"))
        assertFalse(blocks("https://example/".replace("example", "other.example")))
    }

    /** Someone who opens the site itself wants to see it. */
    @Test
    fun aSiteMayLoadItsOwnParts() {
        assertFalse(blocks("https://cdn.ads.example/logo.png", on = "https://www.ads.example/about"))
        assertTrue(blocks("https://partner.example/a.js", on = "https://www.ads.example/about"))
    }

    @Test
    fun whatPagesNeedIsLoaded() {
        assertFalse(blocks("https://free.ads.example/a.js"))
        assertFalse(blocks("https://ads.example/player/main.js"))
        assertTrue(blocks("https://ads.example/players"))
        assertFalse(blocks("https://partner.example/a.js", on = "https://live.news.example.org/1"))
        assertTrue(blocks("https://partner.example/a.js", on = "https://example.org/1"))
    }

    @Test
    fun aRequestWithoutAPageIsJudgedByItselfAlone() = assertTrue(blocks("https://ads.example/", on = null))

    @Test
    fun theListInTheAppKnowsAdvertisementsAndLeavesUsualSitesAlone() {
        val real = BlockedSites.load(ApplicationProvider.getApplicationContext<Context>())
        fun isBlocked(host: String) = real.blocks(link("https://$host/a"), link(page))
        val blocked = listOf("securepubads.g.doubleclick.net", "popads.net", "ib.adnxs.com", "cdn.taboola.com")
        assertEquals(blocked, blocked.filter(::isBlocked))
        val usual = listOf(
            "duckduckgo.com", "www.youtube.com", "i.ytimg.com", "x.com", "www.tiktok.com", "soundcloud.com",
            "www.instagram.com", "vimeo.com", "player.vimeo.com", "www.dailymotion.com", "cdn.jwplayer.com",
            "fonts.gstatic.com", "ajax.googleapis.com", "cdnjs.cloudflare.com", "archive.org", "upload.wikimedia.org",
            "videos.pexels.com", "github.com", "www.bbc.co.uk", "www.aljazeera.net"
        )
        assertEquals(emptyList<String>(), usual.filter(::isBlocked))
    }
}
