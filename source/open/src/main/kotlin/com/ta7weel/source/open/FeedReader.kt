package com.ta7weel.source.open

import android.util.Xml
import com.ta7weel.core.model.FileFormat
import com.ta7weel.source.api.Link
import com.ta7weel.source.api.Post
import com.ta7weel.source.api.RemoteItem
import java.io.InputStream
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException

internal class Feed(val about: Post, val items: List<RemoteItem>)

/**
 * Reads RSS 2.0 and Atom feeds from the top, and stops when the list is long enough. The newest entries come first.
 * See https://www.rssboard.org/rss-specification and https://www.rfc-editor.org/rfc/rfc4287.
 *
 * Android's parser neither loads anything from outside nor resolves entities that a file declares itself.
 */
internal object FeedReader {
    private const val PODCAST = "https://podcastindex.org/namespace/1.0"
    private const val ITUNES = "http://www.itunes.com/dtds/podcast-1.0.dtd"
    private const val COMMONS = "http://backend.userland.com/creativeCommonsRssModule"

    /** Null when it is something else, such as a web page. */
    fun read(input: InputStream): Feed? {
        val xml = Xml.newPullParser()
        try {
            xml.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
            xml.setInput(input, null)
            while (xml.next() != XmlPullParser.START_TAG) {
                if (xml.eventType == XmlPullParser.END_DOCUMENT) return null
            }
            if (xml.name !in setOf("rss", "feed", "RDF")) return null
        } catch (_: XmlPullParserException) {
            return null
        } catch (_: RuntimeException) {
            return null
        }
        return Reader(xml).read()
    }

    private class Reader(private val xml: XmlPullParser) {
        private var title: String? = null
        private var author: String? = null
        private var licence: String? = null
        private var rights: String? = null
        private val items = mutableListOf<RemoteItem>()

        fun read(): Feed {
            try {
                while (items.size <= MAX_ITEMS && xml.next() != XmlPullParser.END_DOCUMENT) {
                    if (xml.eventType == XmlPullParser.START_TAG) channelPart()
                }
            } catch (_: XmlPullParserException) {
                // Many feeds have a mistake somewhere. What came before it is fine.
            } catch (_: RuntimeException) {
                // For some mistakes, such as a prefix that nobody declared, Android's parser has no other word.
            }
            val about = Post(title, author, PostText.licence(licence ?: rights), hasMore = items.size > MAX_ITEMS)
            return Feed(about, items.take(MAX_ITEMS))
        }

        private fun channelPart() {
            when (xml.name) {
                "item", "entry" -> entry()

                // They have a title of their own.
                "image", "textInput" -> skip()

                "title" -> title = title ?: text()

                "author" -> if (xml.namespace == ITUNES) author = text() ?: author

                // Inside the author of an Atom feed.
                "name" -> author = author ?: text()

                "license" -> if (xml.namespace == PODCAST || xml.namespace == COMMONS) licence = licence ?: text()

                "copyright", "rights" -> rights = rights ?: text()
            }
        }

        private fun entry() {
            var name: String? = null
            val files = mutableListOf<RemoteItem>()
            val depth = xml.depth
            while (xml.next() != XmlPullParser.END_DOCUMENT) {
                if (xml.eventType == XmlPullParser.END_TAG && xml.depth == depth) break
                if (xml.eventType != XmlPullParser.START_TAG) continue
                when (xml.name) {
                    "title" -> name = name ?: text()
                    "enclosure" -> file(xml.attribute("url"))?.let(files::add)
                    "link" -> if (xml.attribute("rel") == "enclosure") file(xml.attribute("href"))?.let(files::add)
                    else -> if (xml.depth == depth + 1) skip()
                }
            }
            files.mapTo(items) { it.copy(name = "${name ?: title.orEmpty()}.${it.name}", label = name) }
        }

        /** Its name is only the ending, because the title of the entry can still follow. */
        private fun file(address: String?): RemoteItem? {
            val link = address?.trim()?.let(Link::parse) ?: return null
            val type = xml.attribute("type")?.substringBefore(';')?.trim()?.lowercase()
            val known = FileFormat.fromName(link.path) ?: FileFormat.fromMimeType(type)
            val kind = type?.substringBefore('/')
            if (!usable(known) && kind != "audio" && kind != "video") return null
            return RemoteItem(
                link = link,
                name = (known ?: if (kind == "video") FileFormat.Mp4 else FileFormat.Mp3).extension,
                // Many feeds write 0 or 1 when they do not know it.
                size = xml.attribute("length")?.trim()?.toLongOrNull()?.takeIf { it > 1_000 },
                mimeType = type ?: known?.mimeType
            )
        }

        private fun XmlPullParser.attribute(name: String): String? = getAttributeValue(null, name)

        /** The text up to the end of this element, whatever is in between. */
        private fun text(): String? {
            val depth = xml.depth
            val text = StringBuilder()
            while (xml.next() != XmlPullParser.END_DOCUMENT) {
                if (xml.eventType == XmlPullParser.END_TAG && xml.depth == depth) break
                if (xml.eventType == XmlPullParser.TEXT) text.append(xml.text)
            }
            return PostText.fromHtml(text.toString())
        }

        private fun skip() {
            val depth = xml.depth
            while (xml.next() != XmlPullParser.END_DOCUMENT) {
                if (xml.eventType == XmlPullParser.END_TAG && xml.depth == depth) return
            }
        }
    }
}
