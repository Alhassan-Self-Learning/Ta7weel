package com.ta7weel.feature.intake.browser

import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.MediaKind
import com.ta7weel.source.api.Link
import com.ta7weel.source.api.LinkNames
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Notices the videos and sounds of the page that is open. It only looks at what the page asks for and shows by itself, and
 * never sends anything.
 *
 * The WebView calls [onRequest] on threads of its own, and the rest on the main thread.
 */
internal class PageWatcher(private val rules: PageRules) {
    private class Seen(val find: PageFind, val rank: Int)

    private val current = MutableStateFlow(emptyList<PageFind>())

    /** The largest video on the page first. */
    val finds: StateFlow<List<PageFind>> = current.asStateFlow()

    /** By address, so that a video that is asked for in pieces counts once. */
    private var shown = LinkedHashMap<String, Seen>()

    /** Of a page that was asked for, and is not there yet. */
    private var coming: LinkedHashMap<String, Seen>? = null

    @Synchronized
    fun onRequest(address: String, isPage: Boolean, headers: Map<String, String>, page: String?) {
        if (isPage) coming = LinkedHashMap()
        val link = Link.parse(address) ?: return
        val from = page?.let(Link::parse)
        // What YouTube and the others ask for themselves says nothing. The address of the page does.
        if (from != null && !isPage && rules.hasOwnWay(from)) return
        if (rules.hasOwnWay(link)) {
            if (!isPage) rules.post(link)?.let { add(it, RANK_POST) }
            return
        }
        val isStream = isStream(link)
        val format = LinkNames.fileName(link.address)?.let(FileFormat::fromName)
        val isVideo = when {
            isStream -> true

            // A page that is nothing but a video.
            isPage -> isMedia(format)

            // A player without a video asks for the page that it stands on.
            from != null && isSame(link, from) -> false

            // A player that loads the parts by itself never asks like this. Its parts are no videos on their own.
            !isForElement(headers) -> false

            // Parts of streams have this ending, and no browser plays it on its own.
            else -> format == null || (isMedia(format) && format != FileFormat.MpegTs)
        }
        if (!isVideo) return
        val referer = refererFor(headers.entries.find { it.key.equals("Referer", true) }?.value ?: page, link)
        val kind = kindOf(format, isStream)
        add(PageFind.Media(link, isStream, referer = referer, kind = kind), rankOf(kind, isStream))
    }

    /** The page is there now. Also called when a page only changes its own address, and then nothing ends. */
    @Synchronized
    fun onPageShown() {
        coming?.let { shown = it }
        coming = null
        publish()
    }

    /** What was asked for turned out to be a file, so the page stays. */
    @Synchronized
    fun onPageKept() {
        coming?.let { shown.putAll(it) }
        coming = null
        publish()
    }

    /** True while another page is on its way, and the one on the screen is the old one. */
    @Synchronized
    fun isBetweenPages() = coming != null

    /** Takes the answer of [SCRIPT]. The page could have changed anything in it. */
    @Synchronized
    fun onElements(answer: String, page: String?) {
        if (coming != null) return
        if (page?.let(Link::parse)?.let(rules::hasOwnWay) == true) return
        entriesOf(answer).forEach { onElement(it, page) }
    }

    /** Takes the answer of [PICTURES]. The largest comes first. */
    fun pictures(answer: String, page: String?): List<PageFind.Media> {
        if (page?.let(Link::parse)?.let(rules::hasOwnWay) == true) return emptyList()
        return entriesOf(answer).mapNotNull { entry ->
            val link = Link.parse(entry.optString("address")) ?: return@mapNotNull null
            if (rules.judge(link.address) != PageRules.Verdict.Allowed || rules.hasOwnWay(link)) return@mapNotNull null
            PageFind.Media(
                link,
                isStream = false,
                entry.optInt("width").takeIf { it in SIDES },
                entry.optInt("height").takeIf { it in SIDES },
                refererFor(page, link),
                MediaKind.Image
            )
        }.distinctBy { it.link }.sortedByDescending { (it.width ?: 0) * (it.height ?: 0) }
    }

    private fun entriesOf(answer: String): List<JSONObject> {
        val entries = try {
            // A text in JSON, with JSON inside.
            JSONArray(JSONArray("[$answer]").optString(0))
        } catch (_: JSONException) {
            return emptyList()
        }
        return (0 until minOf(entries.length(), MOST_FINDS)).mapNotNull(entries::optJSONObject)
    }

    private fun onElement(entry: JSONObject, page: String?) {
        val link = Link.parse(entry.optString("address")) ?: return
        if (rules.judge(link.address) != PageRules.Verdict.Allowed || rules.hasOwnWay(link)) return
        val format = LinkNames.fileName(link.address)?.let(FileFormat::fromName)
        val isStream = isStream(link)
        val isElement = entry.optBoolean("element")
        // The address of a player without a video is the one of the page, unless the page is nothing but a video.
        val isPage = page?.let(Link::parse)?.let { isSame(link, it) } == true
        if (isPage && !isMedia(format) && !entry.optBoolean("isFile")) return
        // What a page only names can just as well be another page with a player.
        val isVideo = isStream || isMedia(format) || (isElement && format == null)
        if (!isVideo) return
        val width = entry.optInt("width").takeIf { it in SIDES }
        val height = entry.optInt("height").takeIf { it in SIDES }
        val size = if (width != null && height != null) width * height else 0
        val kind = if (format == null && entry.optBoolean("sound")) MediaKind.Audio else kindOf(format, isStream)
        add(
            PageFind.Media(
                link,
                isStream,
                width.takeIf { size > 0 },
                height.takeIf { size > 0 },
                refererFor(page, link),
                kind
            ),
            RANK_ELEMENT.takeIf { isElement && kind == MediaKind.Video }?.plus(size) ?: rankOf(kind, isStream = false)
        )
    }

    @Synchronized
    fun clear() {
        shown = LinkedHashMap()
        coming = null
        publish()
    }

    private fun add(find: PageFind, rank: Int) {
        val finds = coming ?: shown
        val key = find.link.address.substringBefore('#')
        val before = finds[key]
        if (before == null && finds.size >= MOST_FINDS) return
        if (before != null && before.rank >= rank) return
        // The request knows best who asked, for example a player in a frame of another site.
        val known = (before?.find as? PageFind.Media)?.referer
        finds[key] = Seen(if (find is PageFind.Media && known != null) find.copy(referer = known) else find, rank)
        if (coming == null) publish()
    }

    private fun publish() {
        current.value = shown.values.sortedByDescending { it.rank }.map { it.find }
    }

    companion object {
        private const val MOST_FINDS = 30

        /** Often only the click of a button. */
        private const val RANK_SOUND = 0
        private const val RANK_REQUEST = 1
        private const val RANK_STREAM = 2
        private const val RANK_POST = 3
        private const val RANK_ELEMENT = 4
        private val SIDES = 1..10_000
        private val stream = Regex("\\.(m3u8|mpd)(?![a-z0-9])|format=(m3u8|mpd)", RegexOption.IGNORE_CASE)

        private fun isMedia(format: FileFormat?) = format?.kind == MediaKind.Video || format?.kind == MediaKind.Audio

        /** What has no ending is most often a video. The site is asked before anything is offered. */
        private fun kindOf(format: FileFormat?, isStream: Boolean) =
            if (!isStream && format?.kind == MediaKind.Audio) MediaKind.Audio else MediaKind.Video

        private fun rankOf(kind: MediaKind, isStream: Boolean) = when {
            kind == MediaKind.Audio -> RANK_SOUND
            isStream -> RANK_STREAM
            else -> RANK_REQUEST
        }

        private fun isStream(link: Link) =
            stream.containsMatchIn(link.address.substringBefore('?').substringBefore('#'))

        private fun isSame(one: Link, other: Link) =
            one.address.substringBefore('#') == other.address.substringBefore('#')

        /** An element for video asks for everything from the beginning, and sees later how much it needs. */
        private fun isForElement(headers: Map<String, String>) =
            headers.entries.any { it.key.equals("Range", ignoreCase = true) && it.value.trim() == "bytes=0-" }

        /** What a browser says by default: only the site, and nothing when that would end the encryption. */
        fun refererFor(page: String?, target: Link): String? {
            val from = page?.let(Link::parse) ?: return null
            if (from.isSecure && !target.isSecure) return null
            val start = from.address.indexOf("://") + 3
            val end = from.address.indexOfAny(charArrayOf('/', '?', '#'), start)
            return (if (end < 0) from.address else from.address.substring(0, end)) + "/"
        }

        /**
         * Reads which videos the page shows, and which ones it names for search engines. It changes nothing in the
         * page. [onElements] checks every answer, because the page can change what this finds.
         */
        const val SCRIPT = """(function () {
  var found = [], isFile = /^(video|audio)\//.test(document.contentType);
  function add(address, element, video) {
    if (typeof address !== 'string' || !address || found.length >= 30) return;
    try { address = new URL(address, document.baseURI).href; } catch (e) { return; }
    found.push({
      address: address, element: element, isFile: isFile, sound: !!video && video.tagName === 'AUDIO',
      width: video && video.videoWidth || 0, height: video && video.videoHeight || 0
    });
  }
  // The WebView fills an empty address with the one of the page.
  function named(one) { return (one.getAttribute('src') || '').trim() && one.src; }
  document.querySelectorAll('video,audio').forEach(function (video) {
    add(video.currentSrc || named(video), true, video);
    if (!video.currentSrc) video.querySelectorAll('source').forEach(function (one) { add(named(one), true, video.tagName === 'AUDIO' ? video : null); });
  });
  document.querySelectorAll(
    'meta[property="og:video"],meta[property="og:video:url"],meta[property="og:video:secure_url"],meta[property="og:audio"]'
  ).forEach(function (one) { add(one.content, false, null); });
  document.querySelectorAll('script[type="application/ld+json"]').forEach(function (one) {
    (one.textContent.slice(0, 200000).match(/"contentUrl"\s*:\s*"[^"]{1,4000}"/g) || []).forEach(function (text) {
      try { add(JSON.parse('{' + text + '}').contentUrl, false, null); } catch (e) { }
    });
  });
  return JSON.stringify(found);
})()"""

        /**
         * The pictures of the page that are no buttons or small previews. When one is a link to a picture, that is
         * the large one.
         */
        const val PICTURES = """(function () {
  var found = [];
  document.querySelectorAll('img').forEach(function (one) {
    if (found.length >= 30 || one.naturalWidth < 200 || one.naturalHeight < 200) return;
    var link = one.closest('a[href]');
    var isLarge = link && /\.(jpe?g|png|webp|gif|avif)$/i.test(link.pathname || '');
    found.push({
      address: isLarge ? link.href : one.currentSrc || one.src,
      width: isLarge ? 0 : one.naturalWidth, height: isLarge ? 0 : one.naturalHeight
    });
  });
  return JSON.stringify(found);
})()"""
    }
}
