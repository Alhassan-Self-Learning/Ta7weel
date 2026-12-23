package com.ta7weel.source.open

import com.ta7weel.core.model.FileFormat
import com.ta7weel.source.api.Link
import com.ta7weel.source.api.Post
import com.ta7weel.source.api.PostProblem
import com.ta7weel.source.api.RemoteItem
import com.ta7weel.source.api.Resolution
import org.json.JSONObject

/** Files on Wikimedia Commons. See https://www.mediawiki.org/wiki/API:Imageinfo and Extension:CommonsMetadata. */
internal class CommonsResolver(private val web: OpenWeb) : OpenResolver("wikimedia-commons") {
    override fun matches(link: Link) = title(link) != null

    /** `File:Name.jpg`. A picture that was opened inside another page is named at the end of the address. */
    private fun title(link: Link): String? {
        val url = link.url?.takeIf { link.host in hosts } ?: return null
        val names = listOf(
            url.fragment?.removePrefix("/media/"),
            url.queryParameter("title"),
            url.pathSegments.takeIf { it.first() == "wiki" }?.drop(1)?.joinToString("/")
        )
        return names.filterNotNull().firstOrNull { name -> spaces.any { name.startsWith(it, ignoreCase = true) } }
    }

    override suspend fun ask(link: Link, allowHttp: Boolean): Resolution {
        val title = title(link) ?: return Resolution.NotHere
        val question = web.at(HOST).encodedPath("/w/api.php")
        mapOf(
            "action" to "query",
            "format" to "json",
            "formatversion" to "2",
            "redirects" to "1",
            "prop" to "imageinfo",
            "titles" to title,
            "iiprop" to "url|size|mime|extmetadata",
            "iiurlwidth" to "320",
            "iiextmetadatafilter" to "Artist|LicenseShortName"
        ).forEach { (name, value) -> question.addQueryParameter(name, value) }
        val answer = web.json(question.build())
        answer.optJSONObject("error")?.let {
            throw Refusal(if (it.text("code") == "ratelimited") PostProblem.Busy else PostProblem.Gone)
        }
        val page = answer.optJSONObject("query")?.objects("pages")?.firstOrNull()
        val file = page?.objects("imageinfo")?.firstOrNull() ?: throw Refusal(PostProblem.Gone)
        val name = page.getString("title").substringAfter(':')
        return Resolution.Items(
            items = listOfNotNull(item(file, name)),
            post = Post(
                title = name.substringBeforeLast('.'),
                author = about(file, "Artist"),
                licence = about(file, "LicenseShortName")
            )
        )
    }

    private fun item(file: JSONObject, name: String): RemoteItem? {
        val address = address(file, "url") ?: return null
        val format = FileFormat.fromName(name) ?: FileFormat.fromMimeType(file.text("mime"))
        return RemoteItem(
            link = address,
            name = name,
            size = file.optLong("size").takeIf { it > 0 },
            mimeType = file.text("mime"),
            preview = address(file, "thumburl")
        ).takeIf { usable(format) }
    }

    /** Commons adds marks that tell its statistics where a visitor came from. The file is the same without them. */
    private fun address(file: JSONObject, what: String): Link? {
        val url = file.text(what)?.let(Link::parse)?.url ?: return null
        val marks = url.queryParameterNames.filter { it.startsWith("utm_") }
        return Link.parse(url.newBuilder().apply { marks.forEach(::removeAllQueryParameters) }.build().toString())
    }

    /** What the page says, without its links and colours. */
    private fun about(file: JSONObject, what: String): String? =
        PostText.fromHtml(file.optJSONObject("extmetadata")?.optJSONObject(what)?.text("value"))

    private companion object {
        const val HOST = "commons.wikimedia.org"
        val hosts = setOf(HOST, "commons.m.wikimedia.org")
        val spaces = listOf("File:", "Image:")
    }
}
