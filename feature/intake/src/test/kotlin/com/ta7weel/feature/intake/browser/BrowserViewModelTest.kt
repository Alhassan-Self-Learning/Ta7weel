package com.ta7weel.feature.intake.browser

import android.app.Activity
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.webkit.ServiceWorkerClient
import android.webkit.ServiceWorkerController
import android.webkit.ServiceWorkerWebSettings
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.settings.BrowserPlaces
import com.ta7weel.core.settings.Place
import com.ta7weel.core.settings.PlaceStore
import com.ta7weel.core.settings.SettingsStore
import com.ta7weel.feature.intake.FakePlatform
import com.ta7weel.feature.intake.Incoming
import com.ta7weel.source.api.LinkClassifier
import com.ta7weel.testing.NoNetworkRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowLooper

/** Tabs, bookmarks and what pages ask for. Robolectric loads no page, so the WebView is told what would happen. */
@RunWith(AndroidJUnit4::class)
@Config(shadows = [NoServiceWorkers::class])
class BrowserViewModelTest {
    @get:Rule
    val noNetwork = NoNetworkRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val settings = SettingsStore(context, scope)
    private val bookmarks = PlaceStore.bookmarks(context, scope)
    private val visited = PlaceStore.visited(context, scope)
    private val model = BrowserViewModel(
        context,
        { LinkClassifier.load(context) },
        { FakePlatform("youtube").sources(context) },
        settings,
        BrowserPlaces(bookmarks, visited)
    )
    private val state get() = model.state.value
    private val front get() = model.view.value as WebView
    private val castle = "https://example.org/castle"
    private val beach = "https://example.org/beach"

    @Before
    fun start() {
        OkHttp.initialize(context)
        waitUntil("the settings") { state.places != null }
    }

    @After
    fun end() {
        model.close()
        scope.cancel()
    }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        repeat(200) {
            ShadowLooper.idleMainLooper()
            if (condition()) return
            Thread.sleep(10)
        }
        throw AssertionError("No $what in time, but $state")
    }

    /** As the WebView reports a page that has arrived. */
    private fun arrive(address: String, title: String = address.substringAfterLast('/'), view: WebView = front) {
        shadowOf(view).webViewClient.onPageStarted(view, address, null)
        shadowOf(view).webChromeClient.onReceivedTitle(view, title)
        shadowOf(view).webViewClient.onPageFinished(view, address)
        ShadowLooper.idleMainLooper()
    }

    private fun open(address: String) {
        model.go(address)
        waitUntil("request for $address") {
            (model.view.value as WebView?)?.let { shadowOf(it).lastLoadedUrl } ==
                address
        }
        arrive(address)
    }

    private fun openInNewTab(address: String) {
        model.newTab()
        waitUntil("new tab") { state.address == null }
        open(address)
    }

    @Test
    fun aNewTabLeavesTheOtherPageAsItIs() {
        open(castle)
        val first = front
        openInNewTab(beach)
        assertEquals(listOf("castle", "beach"), state.tabs.map { it.title })
        assertEquals(listOf(false, true), state.tabs.map { it.isFront })
        assertEquals(beach, state.address)

        model.select(state.tabs.first().id)
        assertSame(first, front)
        assertEquals(castle, state.address)
        assertEquals("castle", state.title)
    }

    @Test
    fun backFromAnEmptyTabReturnsToThePages() {
        open(castle)
        model.newTab()
        assertTrue(state.canGoBack)
        model.back()
        assertEquals(castle, state.address)
    }

    @Test
    fun aPageInTheBackgroundChangesNothingOnTheScreen() {
        open(castle)
        val first = front
        openInNewTab(beach)
        arrive("https://example.org/old-town", view = first)
        assertEquals(beach, state.address)
        assertEquals(listOf("old-town", "beach"), state.tabs.map { it.title })
    }

    @Test
    fun closingTheFrontTabShowsTheOneBesideIt() {
        open(castle)
        openInNewTab(beach)
        val closed = front
        model.closeTab(state.tabs.last().id)
        assertEquals(castle, state.address)
        assertEquals(1, state.tabs.size)
        assertTrue(shadowOf(closed).wasDestroyCalled())
    }

    @Test
    fun closingTheLastTabShowsTheStart() {
        open(castle)
        model.closeTab(state.tabs.single().id)
        assertNull(state.address)
        assertNull(model.view.value)
        open(beach)
        assertEquals(1, state.tabs.size)
    }

    @Test
    fun thereIsAnEndToTheNumberOfTabs() {
        open(castle)
        repeat(BrowserViewModel.MOST_TABS + 2) {
            model.openInNewTab("https://example.org/$it")
            ShadowLooper.idleMainLooper()
        }
        waitUntil("the last tab") { state.tabs.size == BrowserViewModel.MOST_TABS }
        assertEquals(BrowserMessage.TooManyTabs, state.message)
    }

    /** As every browser on a phone does it: the page before this one is in the other tab. */
    @Test
    fun backFromTheFirstPageOfALinkReturnsToWhereItWas() {
        open(castle)
        assertFalse(state.canGoBack)
        model.openInNewTab(beach)
        waitUntil("the tab") { state.tabs.size == 2 }
        arrive(beach)
        assertTrue(state.canGoBack)
        model.back()
        assertEquals(castle, state.address)
        assertEquals(1, state.tabs.size)
    }

    @Test
    fun aWindowOfAnotherSiteWaitsForAnAnswer() {
        open(castle)
        model.eventsOfFrontTab().onWindow("https://win.example.net/prize", tapped = null)
        assertEquals("https://win.example.net/prize", state.wanted)
        assertEquals(1, state.tabs.size)
        model.refuseWanted()
        assertNull(state.wanted)

        model.eventsOfFrontTab().onWindow("https://win.example.net/prize", tapped = null)
        model.openWanted()
        waitUntil("the tab") { state.tabs.size == 2 }
        assertEquals("https://win.example.net/prize", shadowOf(front).lastLoadedUrl)
        assertNull(state.wanted)
    }

    @Test
    fun aTappedLinkOpensItsOwnTabAndAnAdvertisementNone() {
        open(castle)
        model.eventsOfFrontTab().onWindow("https://popads.net/a", tapped = "https://popads.net/a")
        assertEquals(1, state.tabs.size)
        assertNull(state.wanted)
        model.eventsOfFrontTab().onWindow("https://other.example.net/a", tapped = "https://other.example.net/a")
        waitUntil("the tab") { state.tabs.size == 2 }
    }

    @Test
    fun noPageOpensAnotherPlatformInANewTab() {
        open(castle)
        model.openInNewTab("https://www.facebook.com/watch/1")
        ShadowLooper.idleMainLooper()
        assertEquals(1, state.tabs.size)
        assertEquals(Incoming.Text("https://www.facebook.com/watch/1"), model.forSheet.value)
    }

    @Test
    fun aPageCanBeABookmarkAndStopBeingOne() {
        open(castle)
        model.toggleBookmark()
        waitUntil("the bookmark") { state.isBookmarked }
        assertEquals(listOf(Place(castle, "castle")), runBlocking { bookmarks.places.first() })
        model.toggleBookmark()
        waitUntil("no bookmark") { !state.isBookmarked }
        assertEquals(emptyList<Place>(), runBlocking { bookmarks.places.first() })
    }

    @Test
    fun visitedPagesAreOnlyKeptWhenAskedFor() {
        open(castle)
        assertEquals(emptyList<Place>(), runBlocking { visited.places.first() })
        model.keepVisited(true)
        waitUntil("the setting") { state.places?.keepsVisited == true }
        open(beach)
        waitUntil("the page") { state.places?.visited == listOf(Place(beach, "beach")) }
        // Nobody would look for an old list after switching it off.
        model.keepVisited(false)
        waitUntil("an empty list") { state.places?.visited?.isEmpty() == true }
        assertEquals(emptyList<Place>(), runBlocking { visited.places.first() })
    }

    @Test
    fun aVideoFillsTheScreenUntilBack() {
        open(castle)
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        model.attach(activity)
        val video = View(context)
        var ended = 0
        shadowOf(front).webChromeClient.onShowCustomView(video, WebChromeClient.CustomViewCallback { ended++ })
        assertTrue(state.isFullScreen)
        assertNotNull(video.parent)
        model.leaveFullScreen()
        assertEquals(1, ended)
        assertFalse(state.isFullScreen)
        assertNull((video.parent as? ViewGroup))
    }

    @Test
    fun theVideoMovesToTheNewScreenWhenThePhoneTurns() {
        open(castle)
        val old = Robolectric.buildActivity(Activity::class.java).setup().get()
        model.attach(old)
        val video = View(context)
        shadowOf(front).webChromeClient.onShowCustomView(video, WebChromeClient.CustomViewCallback { })
        val new = Robolectric.buildActivity(Activity::class.java).setup().get()
        model.attach(new)
        model.detach(old)
        assertTrue(state.isFullScreen)
        assertSame(new.window.decorView, video.rootView)
    }

    @Test
    fun closingTheBrowserEndsEveryTab() {
        open(castle)
        val first = front
        openInNewTab(beach)
        val second = front
        model.close()
        assertTrue(shadowOf(first).wasDestroyCalled() && shadowOf(second).wasDestroyCalled())
        assertEquals(emptyList<TabLabel>(), state.tabs)
        assertNull(state.address)
    }
}

/** Robolectric has no service workers, and the browser refuses them anyway. */
@Implements(ServiceWorkerController::class)
class NoServiceWorkers {
    companion object {
        @Suppress("DEPRECATION")
        @JvmStatic
        @Implementation
        fun getInstance(): ServiceWorkerController = object : ServiceWorkerController() {
            override fun getServiceWorkerWebSettings(): ServiceWorkerWebSettings = throw UnsupportedOperationException()

            override fun setServiceWorkerClient(client: ServiceWorkerClient?) = Unit
        }
    }
}
