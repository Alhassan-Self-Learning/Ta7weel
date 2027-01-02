package com.ta7weel.feature.intake.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.util.AndroidRuntimeException
import android.view.View
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
    val message: BrowserMessage? = null
)

internal enum class BrowserMessage {
    /** The phone has no WebView, or it is switched off. */
    NoWebView,

    /** Android has ended the page. */
    Crashed,

    /** The address is in a private network, or cannot be read. */
    Refused
}

/** The page that is open in the browser. It stays when the phone is turned, until [close]. */
@HiltViewModel
class BrowserViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val classifier: Lazy<LinkClassifier>,
    private val sources: Lazy<OpenSources>
) : ViewModel() {
    private val current = MutableStateFlow(BrowserState())
    internal val state: StateFlow<BrowserState> = current.asStateFlow()
    private val asked = MutableStateFlow<Incoming?>(null)

    /** Something for the sheet: a file behind a link, or a platform with a way of its own. */
    internal val forSheet: StateFlow<Incoming?> = asked.asStateFlow()
    private val currentView = MutableStateFlow<View?>(null)

    /** The page itself. Null before the first one. */
    internal val view: StateFlow<View?> = currentView.asStateFlow()
    private val traces = BrowserTraces(context)
    private var open: Open? = null

    /** Only while the browser is on the screen. [detach] lets go of it when the screen ends. */
    @SuppressLint("StaticFieldLeak")
    private var activity: Activity? = null
    private var starting: Job? = null

    private class Open(val tab: BrowserTab, val watcher: PageWatcher, val rules: PageRules, val watching: Job)

    /** Opens what was typed, or searches for it. */
    internal fun go(text: String) {
        val target = AddressField.read(text) ?: return
        starting?.cancel()
        current.update { it.copy(message = null) }
        starting = viewModelScope.launch { start()?.tab?.open(target) }
    }

    /** Null when this phone cannot show pages. */
    private suspend fun start(): Open? {
        open?.let { return it }
        val rules = withContext(Dispatchers.IO) { PageRules(classifier.get(), sources.get()) }
        val watcher = PageWatcher(rules)
        traces.begin()
        val tab = try {
            BrowserTab(context, rules, watcher, Events())
        } catch (_: AndroidRuntimeException) {
            current.update { BrowserState(message = BrowserMessage.NoWebView) }
            return null
        }
        activity?.let(tab::attach)
        currentView.value = tab.view
        val watching = viewModelScope.launch { watcher.finds.collect { refresh() } }
        return Open(tab, watcher, rules, watching).also { open = it }
    }

    /** While the browser is on the screen. */
    internal fun attach(to: Activity) {
        activity = to
        open?.tab?.attach(to)
    }

    internal fun detach(from: Activity) {
        // After a turn of the phone, the new screen can be there before the old one has gone.
        if (activity != from) return
        activity = null
        open?.tab?.detach()
    }

    /** Runs for as long as the browser can be seen. */
    internal suspend fun watch() {
        while (true) {
            open?.tab?.look()
            delay(LOOK_AGAIN)
        }
    }

    internal fun back() = open?.tab?.view?.goBack() ?: Unit

    internal fun forward() = open?.tab?.view?.goForward() ?: Unit

    internal fun reload() = open?.tab?.view?.reload() ?: Unit

    internal fun stop() = open?.tab?.view?.stopLoading() ?: Unit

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

    internal fun sheetShown() {
        asked.value = null
    }

    /** Ends the page, and removes what it has left. Does nothing when there was none. */
    fun close() {
        starting?.cancel()
        open?.run {
            watching.cancel()
            tab.close()
        }
        open = null
        currentView.value = null
        asked.value = null
        current.value = BrowserState()
        traces.remove()
    }

    override fun onCleared() = close()

    private fun refresh() {
        val open = open ?: return
        val view = open.tab.view
        val link = open.tab.address?.let(Link::parse)
        // The post that fills the page is what people want from it, and not the ones beside it.
        val post = link?.let(open.rules::post)
        current.update {
            it.copy(
                address = open.tab.address,
                title = open.tab.title,
                progress = open.tab.progress.takeIf { done -> done < BrowserTab.DONE },
                canGoBack = view.canGoBack(),
                canGoForward = view.canGoForward(),
                finds = post?.let(::listOf) ?: open.watcher.finds.value,
                message = it.message.takeIf { _ -> it.address == open.tab.address }
            )
        }
    }

    private inner class Events : TabEvents {
        override fun onChanged() = refresh()

        override fun onHandOff(address: String) {
            asked.value = Incoming.Text(address)
        }

        override fun onRefused() = current.update { it.copy(message = BrowserMessage.Refused) }

        override fun onFile(address: String, name: String) {
            val link = Link.parse(address) ?: return
            val rules = open?.rules ?: return
            asked.value = if (rules.hasOwnWay(link)) {
                Incoming.Text(address)
            } else {
                val page = open?.tab?.address
                Incoming.Page(
                    name,
                    listOf(PageFind.Video(link, isStream = false, referer = PageWatcher.refererFor(page, link)))
                )
            }
        }

        override fun onCrashed() {
            close()
            current.value = BrowserState(message = BrowserMessage.Crashed)
        }
    }

    private companion object {
        val LOOK_AGAIN = 1_500.milliseconds
    }
}
