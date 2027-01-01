package com.ta7weel.feature.intake.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.MutableContextWrapper
import android.graphics.Bitmap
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
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream

/** What the open page tells the browser. Always on the main thread. */
internal interface TabEvents {
    /** Another address, title or progress, or another way back or forward. */
    fun onChanged()

    /** The page wanted to go to a platform that Ta7weel never contacts. */
    fun onHandOff(address: String)

    /** The page wanted to go to a place that is not on the internet. */
    fun onRefused()

    /** A link led to a file and not to a page. */
    fun onFile(address: String, name: String)

    /** Android has ended the page, most often because it used too much memory. */
    fun onCrashed()
}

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
            // A link that wants a new window opens in this one.
            setSupportMultipleWindows(false)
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

    /** False when the address is not one for the browser. */
    fun open(target: String): Boolean {
        if (!mayOpen(target)) return false
        view.loadUrl(target)
        return true
    }

    /** Looks at the page again, because many videos only appear when somebody plays them. */
    fun look() {
        if (watcher.isBetweenPages()) return
        val page = address ?: return
        view.evaluateJavascript(PageWatcher.SCRIPT) { if (page == address) watcher.onElements(it.orEmpty(), page) }
    }

    fun close() {
        view.stopLoading()
        detach()
        view.clearHistory()
        view.clearCache(true)
        view.destroy()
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
        }

        private fun update(url: String?) {
            if (url != null && url != address) {
                address = url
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
