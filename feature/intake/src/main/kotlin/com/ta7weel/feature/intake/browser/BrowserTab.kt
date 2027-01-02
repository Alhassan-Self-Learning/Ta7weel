package com.ta7weel.feature.intake.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.ServiceWorkerClient
import android.webkit.ServiceWorkerController
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebView.HitTestResult
import android.webkit.WebViewClient
import androidx.compose.runtime.Immutable
import com.ta7weel.source.api.Link
import java.io.ByteArrayInputStream

/** What the open page tells the browser. Always on the main thread. */
internal interface TabEvents {
    /** Another address, title or progress, or another way back or forward. */
    fun onChanged()

    /** The page wanted to go to a platform that Ta7weel never contacts. */
    fun onHandOff(address: String)

    /** The page wanted to go to a place that is not on the internet. */
    fun onRefused()

    /** The page wants a new window. [tapped] is the link under the finger, if there was one. */
    fun onWindow(address: String, tapped: String?)

    /** The page on the screen leads to an advertisement by itself. */
    fun onAdvertisement(address: String)

    /** Somebody has pressed a link or a picture for a moment. */
    fun onPressed(pressed: Pressed)

    /** A video wants the whole screen, in a view of its own. */
    fun onFullScreen(video: View, callback: WebChromeClient.CustomViewCallback)

    fun onFullScreenEnded()

    /** A page has arrived. */
    fun onArrived(address: String, title: String?)

    /** A link led to a file and not to a page. */
    fun onFile(address: String, name: String)

    /** Android has ended the page, most often because it used too much memory. */
    fun onCrashed()
}

/** What is under the finger: an address that it leads to, a picture, or both. */
@Immutable
internal data class Pressed(val link: String?, val picture: String?)

/**
 * One page with Android's WebView, the only place besides :core:network that connects to the internet.
 *
 * Each address passes [rules] before anything is sent to it. Two things cannot be asked: where a picture or a script
 * is redirected to, and which computer a name stands for. So this is open to the whole internet, as every browser is.
 * Nothing that is found here is downloaded here.
 */
@SuppressLint("SetJavaScriptEnabled")
internal class BrowserTab(
    private val context: Context,
    private val rules: PageRules,
    private val watcher: PageWatcher,
    /** Null while advertisements may load. */
    private val blocked: () -> BlockedSites?,
    private val events: TabEvents
) {
    /** The page outlives the activity when the phone is turned, and must not hold on to the old one. */
    private val holder = MutableContextWrapper(context)
    val view = WebView(holder)

    /** The page on the screen. Read by the threads of the WebView. */
    @Volatile
    var address: String? = null
        private set
    var title: String? = null
        private set

    /** The page that was asked for last. What it loads can come before [address] has changed. */
    @Volatile
    private var coming: String? = null

    /** Takes the address of a new window, and shows nothing. */
    private var window: WebView? = null
    var progress = DONE
        private set

    init {
        view.layoutParams =
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        view.settings.run {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            setGeolocationEnabled(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            javaScriptCanOpenWindowsAutomatically = false
            // Otherwise a window that an advertisement opens takes the place of the page.
            setSupportMultipleWindows(true)
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, false)
        // A worker of a site would ask behind the page, unseen by the rules, and would stay after the page.
        ServiceWorkerController.getInstance().setServiceWorkerClient(NoWorkers)
        view.webViewClient = Pages()
        view.webChromeClient = Chrome()
        view.setOnLongClickListener { press() }
        view.setDownloadListener { url, _, disposition, type, _ ->
            watcher.onPageKept()
            progress = DONE
            events.onChanged()
            events.onFile(url, URLUtil.guessFileName(url, disposition, type))
        }
    }

    fun attach(activity: Activity) {
        holder.baseContext = activity
        view.onResume()
    }

    fun detach() {
        view.onPause()
        (view.parent as? ViewGroup)?.removeView(view)
        holder.baseContext = context
    }

    /** Another tab comes to the front. Nobody would know where the sound comes from. */
    fun hush() = view.evaluateJavascript(HUSH, null)

    /** False when the address is not one for the browser. */
    fun open(target: String): Boolean {
        if (!mayOpen(target)) return false
        view.loadUrl(target)
        return true
    }

    /** True when the video that fills the screen is higher than wide. Unknown ones are taken as wide. */
    fun askShape(answer: (isUpright: Boolean) -> Unit) = view.evaluateJavascript(SHAPE) { answer(it == "true") }

    private fun press(): Boolean {
        if (view.hitTestResult.type !in pressable) return false
        underFinger { link, picture ->
            // A link around a picture counts as both.
            val pressed = Pressed(link?.takeIf(::isOnWeb), picture?.takeIf(::isOnWeb))
            if (pressed.link != null || pressed.picture != null) events.onPressed(pressed)
        }
        return true
    }

    private fun underFinger(answer: (link: String?, picture: String?) -> Unit) = view.requestFocusNodeHref(
        Handler(Looper.getMainLooper()) {
            answer(it.data.getString("url"), it.data.getString("src"))
            true
        }.obtainMessage()
    )

    private fun isOnWeb(target: String) = Link.parse(target) != null

    /** Looks at the page again, because many videos only appear when somebody plays them. */
    fun look() {
        if (watcher.isBetweenPages()) return
        val page = address ?: return
        view.evaluateJavascript(PageWatcher.SCRIPT) { if (page == address) watcher.onElements(it.orEmpty(), page) }
    }

    fun pictures(answer: (List<PageFind.Media>) -> Unit) {
        val page = address
        view.evaluateJavascript(PageWatcher.PICTURES) { answer(watcher.pictures(it.orEmpty(), page)) }
    }

    /** With [isLast], the cache goes too. All tabs share it. */
    fun close(isLast: Boolean) {
        closeWindow()
        view.stopLoading()
        detach()
        view.clearHistory()
        if (isLast) view.clearCache(true)
        view.destroy()
    }

    private fun closeWindow() {
        window?.destroy()
        window = null
    }

    private fun isAd(target: String, page: String?): Boolean {
        val link = Link.parse(target) ?: return false
        return blocked()?.blocks(link, page?.let(Link::parse)) == true
    }

    /**
     * Finds out where a new window wants to go, in a view that nobody sees and that sends nothing. An opened window
     * could also do things to the page it came from, and this way it never can.
     */
    private fun openWindow(tapped: String?, answer: Message) {
        closeWindow()
        val probe = WebView(context)
        window = probe
        val found = { target: String ->
            if (window === probe) {
                closeWindow()
                events.onWindow(target, tapped)
            }
        }
        probe.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val target = request.url.toString()
                // Not at once, because this is in the middle of a call from the view that ends.
                if (isOnWeb(target)) this@BrowserTab.view.post { found(target) }
                return true
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                val target = request.url.toString()
                if (request.isForMainFrame && isOnWeb(target)) this@BrowserTab.view.post { found(target) }
                return refusal()
            }
        }
        (answer.obj as WebView.WebViewTransport).webView = probe
        answer.sendToTarget()
    }

    private fun mayOpen(target: String): Boolean = when (rules.judge(target)) {
        PageRules.Verdict.Allowed -> true

        PageRules.Verdict.HandOff -> {
            events.onHandOff(target)
            false
        }

        PageRules.Verdict.Refused -> {
            events.onRefused()
            false
        }
    }

    private inner class Pages : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val target = request.url.toString()
            val scheme = request.url.scheme?.lowercase()
            return when {
                // Other kinds open apps, and advertisements like to do that by themselves.
                scheme != "http" && scheme != "https" -> scheme != "about"

                request.isForMainFrame && isAd(target, address) -> {
                    events.onAdvertisement(target)
                    true
                }

                request.isForMainFrame -> !mayOpen(target)

                else -> rules.judge(target) != PageRules.Verdict.Allowed
            }
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val target = request.url.toString()
            val verdict = rules.judge(target)
            if (verdict != PageRules.Verdict.Allowed) {
                // A form can lead there too, and WebView does not ask about those before.
                if (request.isForMainFrame) this@BrowserTab.view.post { mayOpen(target) }
                return refusal()
            }
            if (request.isForMainFrame) {
                coming = target
            } else if (isAd(target, coming)) {
                return refusal()
            }
            watcher.onRequest(target, request.isForMainFrame, request.requestHeaders.orEmpty(), address)
            return null
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) = update(url)

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            update(url)
            watcher.onPageShown()
        }

        override fun onPageFinished(view: WebView, url: String?) {
            update(url)
            watcher.onPageShown()
            look()
            if (url != null && isOnWeb(url)) events.onArrived(url, title)
        }

        private fun update(url: String?) {
            if (url != null && url != address) {
                address = url
                coming = url
                title = null
            }
            events.onChanged()
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            events.onCrashed()
            return true
        }
    }

    private inner class Chrome : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            progress = newProgress
            events.onChanged()
        }

        override fun onCreateWindow(
            view: WebView,
            isDialog: Boolean,
            isUserGesture: Boolean,
            resultMsg: Message
        ): Boolean {
            if (!isUserGesture) return false
            val type = view.hitTestResult.type
            if (type == HitTestResult.SRC_ANCHOR_TYPE || type == HitTestResult.SRC_IMAGE_ANCHOR_TYPE) {
                underFinger { link, _ -> openWindow(link, resultMsg) }
            } else {
                openWindow(null, resultMsg)
            }
            return true
        }

        override fun onShowCustomView(video: View, callback: CustomViewCallback) = events.onFullScreen(video, callback)

        override fun onHideCustomView() = events.onFullScreenEnded()

        override fun onReceivedTitle(view: WebView, newTitle: String?) {
            title = newTitle
            events.onChanged()
        }
    }

    private object NoWorkers : ServiceWorkerClient() {
        override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse = refusal()
    }

    companion object {
        const val DONE = 100
        private val pressable =
            listOf(HitTestResult.SRC_ANCHOR_TYPE, HitTestResult.SRC_IMAGE_ANCHOR_TYPE, HitTestResult.IMAGE_TYPE)
        private const val HUSH =
            "document.querySelectorAll('video,audio').forEach(function (one) { one.pause(); })"
        private const val SHAPE = """(function () {
  var shown = document.fullscreenElement;
  var video = shown && (shown.tagName === 'VIDEO' ? shown : shown.querySelector('video'));
  return !!video && video.videoHeight > video.videoWidth;
})()"""

        private fun refusal() = WebResourceResponse(
            "text/plain",
            "utf-8",
            403,
            "Refused",
            emptyMap(),
            ByteArrayInputStream(ByteArray(0))
        )
    }
}
