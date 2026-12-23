package com.ta7weel.engine.document

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintResults
import android.text.Html
import android.util.AndroidRuntimeException
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.ta7weel.engine.api.Paper
import com.ta7weel.engine.document.text.DocumentFonts
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Draws a web page with Android's WebView and prints it to a PDF.
 *
 * The page gets nothing but its own text. Scripts are off, and every address it asks for is refused, on the internet as
 * well as on the phone. Pictures inside the page itself still work.
 */
internal class HtmlPages(
    private val context: Context,
    private val fonts: DocumentFonts,
    private val guard: (String, String) -> String = HtmlGuard::guarded
) {
    /** What the last page asked for and did not get. For tests. */
    val refused = CopyOnWriteArrayList<String>()

    /** Throws an [IOException] when this phone cannot do it this way. */
    suspend fun write(html: String, paper: Paper, margin: Int, output: File) {
        refused.clear()
        try {
            withTimeout(LONGEST) { withContext(Dispatchers.Main) { print(html, paper, margin, output) } }
        } catch (e: TimeoutCancellationException) {
            throw IOException("The page took too long", e)
        } catch (e: AndroidRuntimeException) {
            // Someone has switched off or removed the WebView of this phone.
            throw IOException("There is no WebView", e)
        } catch (e: LinkageError) {
            throw IOException("Android has closed its print callbacks", e)
        }
    }

    private suspend fun print(html: String, paper: Paper, margin: Int, output: File) {
        val view = WebView(context)
        try {
            view.lockDown()
            view.load(guard(html, fonts.css()))
            val attributes = PrintAttributes.Builder()
                .setMediaSize(
                    if (paper ==
                        Paper.Letter
                    ) {
                        PrintAttributes.MediaSize.NA_LETTER
                    } else {
                        PrintAttributes.MediaSize.ISO_A4
                    }
                )
                .setResolution(PrintAttributes.Resolution("pdf", "pdf", DOTS_PER_INCH, DOTS_PER_INCH))
                .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
                .setMinMargins((margin * 1000 / 72).let { PrintAttributes.Margins(it, it, it, it) })
                .build()
            val adapter = view.createPrintDocumentAdapter("page")
            adapter.onStart()
            try {
                adapter.layOut(attributes)
                withContext(Dispatchers.IO) {
                    ParcelFileDescriptor.open(
                        output,
                        ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_CREATE or
                            ParcelFileDescriptor.MODE_TRUNCATE
                    )
                }.use { adapter.write(it) }
            } finally {
                adapter.onFinish()
            }
        } finally {
            view.stopLoading()
            view.destroy()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun WebView.lockDown() = settings.run {
        javaScriptEnabled = false
        blockNetworkLoads = true
        allowFileAccess = false
        allowContentAccess = false
        domStorageEnabled = false
        setGeolocationEnabled(false)
        cacheMode = WebSettings.LOAD_NO_CACHE
        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
    }

    private suspend fun WebView.load(html: String) = suspendCancellableCoroutine { waiting ->
        webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                if (waiting.isActive) waiting.resume(Unit)
            }

            /** Links and redirects lead nowhere. */
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                refused += request.url.toString()
                return true
            }

            /** Called on another thread for whatever the page wants to load. */
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                if (request.url.isInsideThePage) return null
                refused += request.url.toString()
                return WebResourceResponse(
                    "text/plain",
                    "utf-8",
                    403,
                    "Refused",
                    emptyMap(),
                    ByteArrayInputStream(ByteArray(0))
                )
            }

            /** Without this, a page that brings the WebView down would take Ta7weel along. */
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                if (waiting.isActive) waiting.resumeWithException(IOException("The WebView stopped"))
                return true
            }
        }
        loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
    }

    private val Uri.isInsideThePage get() = scheme == "data" || scheme == "about"

    private suspend fun PrintDocumentAdapter.layOut(attributes: PrintAttributes) = waitFor { signal, end ->
        onLayout(null, attributes, signal, PrintResults.layout(end), Bundle())
    }

    private suspend fun PrintDocumentAdapter.write(output: ParcelFileDescriptor) = waitFor { signal, end ->
        onWrite(arrayOf(PageRange.ALL_PAGES), output, signal, PrintResults.write(end))
    }

    private suspend fun waitFor(start: (CancellationSignal, (String?) -> Unit) -> Unit) =
        suspendCancellableCoroutine { waiting ->
            val signal = CancellationSignal()
            waiting.invokeOnCancellation { signal.cancel() }
            start(signal) { problem ->
                if (!waiting.isActive) return@start
                if (problem == null) waiting.resume(Unit) else waiting.resumeWithException(IOException(problem))
            }
        }

    private companion object {
        val LONGEST = 60.seconds
        const val DOTS_PER_INCH = 300
    }
}

/** Puts the rules and the fonts in front of everything a page says. */
internal object HtmlGuard {
    /** A second lock behind the WebView's own settings. */
    private const val RULES =
        "<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; style-src 'unsafe-inline'; " +
            "img-src data:; font-src data:; form-action 'none'; base-uri 'none'\">"

    private val head = Regex("<head(\\s[^>]*)?>", RegexOption.IGNORE_CASE)
    private val start =
        Regex(
            "^\\s*(<!--.*?-->\\s*)*(<!doctype[^>]*>)?\\s*(<!--.*?-->\\s*)*(<html(\\s[^>]*)?>)?",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )

    fun guarded(html: String, css: String): String {
        val first = start.find(html)?.range?.last?.plus(1) ?: 0
        // Only a head that comes first. The word can stand anywhere in the text.
        val own = head.find(html, first)?.takeIf { html.substring(first, it.range.first).isBlank() }
        val at = own?.range?.last?.plus(1) ?: first
        val extra = "$RULES<style>$css</style>"
        return html.substring(0, at) + (if (own == null) "<head>$extra</head>" else extra) + html.substring(at)
    }

    private val hidden = Regex(
        "<!--.*?-->|<(script|style|head|title)(\\s[^>]*)?>.*?</\\1\\s*>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    /** Only the text and its sizes. Android asks nobody for the pictures and leaves a small box instead. */
    fun textOf(html: String): CharSequence {
        val text = Html.fromHtml(hidden.replace(html, " "), Html.FROM_HTML_MODE_LEGACY, { null }, null)
        return text.trimEnd()
    }
}
