package com.ta7weel.feature.intake.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.util.AndroidRuntimeException
import android.view.View
import android.webkit.WebChromeClient
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.MediaKind
import com.ta7weel.core.settings.BrowserPlaces
import com.ta7weel.core.settings.Place
import com.ta7weel.core.settings.SettingsStore
import com.ta7weel.feature.intake.Incoming
import com.ta7weel.source.api.Link
import com.ta7weel.source.api.LinkClassifier
import com.ta7weel.source.api.OpenSources
import dagger.Lazy
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
internal data class BrowserState(
    /** Null before anything was opened. */
    val address: String? = null,
    val title: String? = null,
    /** In percent. Null while nothing is loading. */
    val progress: Int? = null,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    /** What can be downloaded from the page. */
    val finds: List<PageFind> = emptyList(),
    val message: BrowserMessage? = null,
    val tabs: List<TabLabel> = emptyList(),
    /** Where the page wants to go in a new window, until somebody has answered. */
    val wanted: String? = null,
    val pressed: Pressed? = null,
    val isFullScreen: Boolean = false,
    /** Null until they are read from the phone. */
    val places: PlacesState? = null,
    val blocksAds: Boolean = true
) {
    val isBookmarked: Boolean get() = places?.bookmarks?.any { it.address == address } == true
}

@Immutable
internal data class TabLabel(val id: Int, val address: String?, val title: String?, val isFront: Boolean)

@Immutable
internal data class PlacesState(
    val bookmarks: List<Place> = emptyList(),
    val visited: List<Place> = emptyList(),
    val keepsVisited: Boolean = false
)

internal enum class BrowserMessage {
    /** The phone has no WebView, or it is switched off. */
    NoWebView,

    /** Android has ended the page. */
    Crashed,

    /** The address is in a private network, or cannot be read. */
    Refused,

    TooManyTabs,

    /** Somebody asked for the pictures of the page, and there are none of a useful size. */
    NoPictures
}

/** The pages that are open in the browser. They stay when the phone is turned, until [close]. */
@HiltViewModel
class BrowserViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val classifier: Lazy<LinkClassifier>,
    private val sources: Lazy<OpenSources>,
    private val settings: SettingsStore,
    private val places: BrowserPlaces
) : ViewModel() {
    private val current = MutableStateFlow(BrowserState())
    internal val state: StateFlow<BrowserState> = current.asStateFlow()
    private val asked = MutableStateFlow<Incoming?>(null)

    /** Something for the sheet: a file behind a link, or a platform with a way of its own. */
    internal val forSheet: StateFlow<Incoming?> = asked.asStateFlow()
    private val currentView = MutableStateFlow<View?>(null)

    /** The page itself. Null before the first one, and in a new tab. */
    internal val view: StateFlow<View?> = currentView.asStateFlow()
    private val traces = BrowserTraces(context)

    /** What every page needs, once the first one is opened. */
    private class Tools(val rules: PageRules, val blocked: BlockedSites)

    private var tools: Tools? = null
    private val tabs = mutableListOf<Open>()

    /** Null in a new tab, which becomes one of [tabs] with its first page. */
    private var front: Open? = null
    private var lastId = 0

    /** Only while the browser is on the screen. [detach] lets go of it when the screen ends. */
    @SuppressLint("StaticFieldLeak")
    private var activity: Activity? = null
    private val fullScreen = FullScreen { isOn -> current.update { it.copy(isFullScreen = isOn) } }
    private var starting: Job? = null

    private class Open(
        val id: Int,
        /** The tab with the link that has opened this one. */
        val opener: Open?,
        val watcher: PageWatcher
    ) {
        lateinit var tab: BrowserTab
        lateinit var watching: Job
    }

    init {
        viewModelScope.launch {
            combine(places.bookmarks.places, places.visited.places, settings.settings) { bookmarks, visited, chosen ->
                PlacesState(bookmarks, visited, chosen.keepVisited) to chosen.blockAds
            }.collect { (places, blocksAds) ->
                current.update { it.copy(places = places, blocksAds = blocksAds) }
            }
        }
    }

    /** Opens what was typed, or searches for it. */
    internal fun go(text: String) {
        val target = AddressField.read(text) ?: return
        current.update { it.copy(message = null, wanted = null) }
        front?.let {
            it.tab.open(target)
            return
        }
        openTab(target, opener = null)
    }

    /** An empty one, for the next address. */
    internal fun newTab() {
        if (front != null && !hasRoom()) return
        show(null)
    }

    internal fun openInNewTab(address: String) {
        released()
        if (hasRoom()) openTab(address, front)
    }

    private fun hasRoom(): Boolean {
        if (tabs.size < MOST_TABS) return true
        current.update { it.copy(message = BrowserMessage.TooManyTabs) }
        return false
    }

    private fun openTab(target: String, opener: Open?) {
        starting?.cancel()
        starting = viewModelScope.launch {
            val tools = tools ?: withContext(Dispatchers.IO) {
                Tools(PageRules(classifier.get(), sources.get()), BlockedSites.load(context))
            }.also { tools = it }
            // Nothing is opened for an address that would be refused.
            when (tools.rules.judge(target)) {
                PageRules.Verdict.Allowed -> start(tools, opener)?.tab?.open(target)
                PageRules.Verdict.HandOff -> asked.value = Incoming.Text(target)
                PageRules.Verdict.Refused -> current.update { it.copy(message = BrowserMessage.Refused) }
            }
        }
    }

    /** Null when this phone cannot show pages. */
    private fun start(tools: Tools, opener: Open?): Open? {
        traces.begin()
        val open = Open(++lastId, opener, PageWatcher(tools.rules))
        open.tab = try {
            BrowserTab(
                context,
                tools.rules,
                open.watcher,
                blocked = { tools.blocked.takeIf { current.value.blocksAds } },
                Events(open)
            )
        } catch (_: AndroidRuntimeException) {
            current.update { it.copy(message = BrowserMessage.NoWebView) }
            return null
        }
        open.watching = viewModelScope.launch { open.watcher.finds.collect { refresh() } }
        tabs.add(tabs.indexOf(opener) + 1 + (if (opener == null) tabs.size else 0), open)
        show(open)
        return open
    }

    private fun show(open: Open?) {
        if (open !== front) {
            fullScreen.end()
            front?.tab?.run {
                hush()
                detach()
            }
        }
        front = open
        activity?.let { open?.tab?.attach(it) }
        currentView.value = open?.tab?.view
        current.update { it.copy(message = null, wanted = null, pressed = null) }
        refresh()
    }

    internal fun select(id: Int) {
        tabs.find { it.id == id }?.let(::show)
    }

    internal fun closeTab(id: Int) {
        val open = tabs.find { it.id == id } ?: return
        val place = tabs.indexOf(open)
        tabs.remove(open)
        if (open === front) show(open.opener?.takeIf { it in tabs } ?: tabs.getOrNull(place) ?: tabs.lastOrNull())
        end(open)
        refresh()
    }

    private fun end(open: Open) {
        open.watching.cancel()
        open.tab.close(isLast = tabs.isEmpty())
    }

    /** While the browser is on the screen. */
    internal fun attach(to: Activity) {
        activity = to
        front?.tab?.attach(to)
        fullScreen.attach(to)
    }

    internal fun detach(from: Activity) {
        fullScreen.detach(from, isTurning = from.isChangingConfigurations)
        // After a turn of the phone, the new screen can be there before the old one has gone.
        if (activity != from) return
        activity = null
        front?.tab?.detach()
    }

    /** Runs for as long as the browser can be seen. */
    internal suspend fun watch() {
        while (true) {
            front?.tab?.look()
            delay(LOOK_AGAIN)
        }
    }

    /** From the first page of a tab, back leads to the tab with the link, and from a new tab to the page before. */
    internal fun back() {
        val open = front
        if (open == null) {
            tabs.lastOrNull()?.let(::show)
            return
        }
        if (open.tab.view.canGoBack()) {
            open.tab.view.goBack()
        } else if (open.hasOpener()) {
            closeTab(open.id)
        }
    }

    private fun Open.hasOpener() = opener != null && opener in tabs

    internal fun forward() = front?.tab?.view?.goForward() ?: Unit

    internal fun reload() = front?.tab?.view?.reload() ?: Unit

    internal fun stop() = front?.tab?.view?.stopLoading() ?: Unit

    internal fun leaveFullScreen() = fullScreen.end()

    internal fun openWanted() {
        val target = current.value.wanted ?: return
        refuseWanted()
        openInNewTab(target)
    }

    internal fun refuseWanted() = current.update { it.copy(wanted = null) }

    /** The sheet for what was pressed is closed. */
    internal fun released() = current.update { it.copy(pressed = null) }

    internal fun toggleBookmark() {
        val now = current.value
        val address = now.address ?: return
        viewModelScope.launch {
            if (now.isBookmarked) {
                places.bookmarks.remove(address)
            } else {
                places.bookmarks.add(Place(address, now.title.orEmpty()))
            }
        }
    }

    internal fun removeBookmark(address: String) {
        viewModelScope.launch { places.bookmarks.remove(address) }
    }

    /** Switched off, the list goes as well. */
    internal fun keepVisited(isOn: Boolean) {
        viewModelScope.launch {
            settings.update { it.copy(keepVisited = isOn) }
            if (!isOn) places.visited.clear()
        }
    }

    internal fun clearVisited() {
        viewModelScope.launch { places.visited.clear() }
    }

    /** The page is loaded again, because what it has loaded already stays. */
    internal fun blockAds(isOn: Boolean) {
        current.update { it.copy(blocksAds = isOn) }
        viewModelScope.launch { settings.update { it.copy(blockAds = isOn) } }
        reload()
    }

    /** Hands over what was found on the page, in the order of the list. */
    internal fun download() {
        val now = current.value
        val only = now.finds.singleOrNull()
        asked.value = when {
            now.finds.isEmpty() -> null
            only is PageFind.Post -> Incoming.Text(only.link.address)
            else -> Incoming.Page(now.title, now.finds)
        }
    }

    /** The same way as for a link that is pasted. */
    internal fun downloadLink(address: String) {
        released()
        asked.value = Incoming.Text(address)
    }

    /** Pictures are on every page, so they are only looked for when somebody asks. */
    internal fun pictures() {
        val tab = front?.tab ?: return
        tab.pictures { found ->
            if (found.isEmpty()) {
                current.update { it.copy(message = BrowserMessage.NoPictures) }
            } else {
                asked.value = Incoming.Page(tab.title, found)
            }
        }
    }

    /** The server hears on which site it was, as for everything that is found on a page. */
    internal fun downloadPicture(address: String) {
        released()
        val link = Link.parse(address) ?: return
        val referer = PageWatcher.refererFor(front?.tab?.address, link)
        asked.value = Incoming.Page(
            front?.tab?.title,
            listOf(PageFind.Media(link, isStream = false, referer = referer, kind = MediaKind.Image))
        )
    }

    internal fun sheetShown() {
        asked.value = null
    }

    /** Ends the pages, and removes what they have left. Does nothing when there were none. */
    fun close() {
        starting?.cancel()
        fullScreen.end()
        while (tabs.isNotEmpty()) end(tabs.removeAt(tabs.lastIndex))
        front = null
        currentView.value = null
        asked.value = null
        current.update { BrowserState(places = it.places, blocksAds = it.blocksAds) }
        traces.remove()
    }

    override fun onCleared() = close()

    private fun refresh() {
        val open = front
        val view = open?.tab?.view
        val rules = tools?.rules
        val link = open?.tab?.address?.let(Link::parse)
        // The post that fills the page is what people want from it, and not the ones beside it.
        val post = link?.let { rules?.post(it) }
        current.update {
            it.copy(
                address = open?.tab?.address,
                title = open?.tab?.title,
                progress = open?.tab?.progress?.takeIf { done -> done < BrowserTab.DONE },
                canGoBack = if (open == null) tabs.isNotEmpty() else open.tab.view.canGoBack() || open.hasOpener(),
                canGoForward = view?.canGoForward() == true,
                finds = post?.let(::listOf) ?: open?.watcher?.finds?.value.orEmpty(),
                message = it.message.takeIf { _ -> it.address == open?.tab?.address },
                tabs = tabs.map { one -> TabLabel(one.id, one.tab.address, one.tab.title, one === open) }
            )
        }
    }

    @VisibleForTesting
    internal fun eventsOfFrontTab(): TabEvents = Events(checkNotNull(front))

    private inner class Events(private val open: Open) : TabEvents {
        /** A page in the background must not change what somebody reads in another one. */
        private val isFront get() = open === front

        override fun onChanged() = refresh()

        override fun onHandOff(address: String) {
            if (isFront) asked.value = Incoming.Text(address)
        }

        override fun onRefused() {
            if (isFront) current.update { it.copy(message = BrowserMessage.Refused) }
        }

        override fun onWindow(address: String, tapped: String?) {
            if (!isFront) return
            val page = open.tab.address
            val isAd = current.value.blocksAds && Link.parse(address)?.let {
                tools?.blocked?.blocks(it, page?.let(Link::parse))
            } == true
            when (PopUps.judge(page, address, tapped, isAd)) {
                PopUps.Answer.Open -> openInNewTab(address)
                PopUps.Answer.Ask -> current.update { it.copy(wanted = address) }
                PopUps.Answer.Drop -> Unit
            }
        }

        override fun onAdvertisement(address: String) {
            if (isFront) current.update { it.copy(wanted = address) }
        }

        override fun onPressed(pressed: Pressed) {
            if (isFront) current.update { it.copy(pressed = pressed) }
        }

        override fun onFullScreen(video: View, callback: WebChromeClient.CustomViewCallback) {
            if (!isFront) return callback.onCustomViewHidden()
            fullScreen.show(video, callback)
            open.tab.askShape(fullScreen::turn)
        }

        override fun onFullScreenEnded() {
            if (isFront) fullScreen.end()
        }

        override fun onArrived(address: String, title: String?) {
            if (current.value.places?.keepsVisited != true) return
            viewModelScope.launch { places.visited.add(Place(address, title.orEmpty())) }
        }

        override fun onFile(address: String, name: String) {
            val link = Link.parse(address) ?: return
            val rules = tools?.rules ?: return
            asked.value = if (rules.hasOwnWay(link)) {
                Incoming.Text(address)
            } else {
                val page = open.tab.address
                Incoming.Page(
                    name,
                    listOf(
                        PageFind.Media(
                            link,
                            isStream = false,
                            referer = PageWatcher.refererFor(page, link),
                            kind = FileFormat.fromName(name)?.kind ?: MediaKind.Document
                        )
                    )
                )
            }
        }

        /** All pages share one process, so all of them have ended. Each view still has to hear of it before. */
        override fun onCrashed() {
            viewModelScope.launch {
                close()
                current.update { it.copy(message = BrowserMessage.Crashed) }
            }
        }
    }

    internal companion object {
        /** Each one keeps its page in memory. */
        const val MOST_TABS = 10
        private val LOOK_AGAIN = 1_500.milliseconds
    }
}
