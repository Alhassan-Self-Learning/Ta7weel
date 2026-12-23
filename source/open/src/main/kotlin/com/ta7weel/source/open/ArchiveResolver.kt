package com.ta7weel.source.open

import com.ta7weel.core.model.FileFormat
import com.ta7weel.source.api.Link
import com.ta7weel.source.api.Post
import com.ta7weel.source.api.PostProblem
import com.ta7weel.source.api.RemoteItem
import com.ta7weel.source.api.Resolution
import org.json.JSONObject

/** Items of the Internet Archive. See https://archive.org/developers/md-read.html. */
internal class ArchiveResolver(private val web: OpenWeb) : OpenResolver("internet-archive") {
    override fun matches(link: Link) = place(link) != null

    /** The item, and the file in it when the address names one. */
    private fun place(link: Link): Pair<String, String?>? {
        val parts = link.url?.takeIf { link.host in hosts }?.pathSegments?.filter(String::isNotEmpty) ?: return null
        if (parts.size < 2 || parts[0] !in pages || !item.matches(parts[1])) return null
        return parts[1] to parts.drop(2).joinToString("/").ifEmpty { null }
    }

    override suspend fun ask(link: Link, allowHttp: Boolean): Resolution {
        val (id, wanted) = place(link) ?: return Resolution.NotHere
        val answer = web.json(web.at(HOST).encodedPath("/metadata/").addPathSegment(id).build())
        val about = answer.optJSONObject("metadata")
        when {
            // For an item that is not there, the answer is an empty one.
            answer.optBoolean("is_dark") || about == null -> throw Refusal(PostProblem.Gone)

            // Books that are lent, one reader at a time.
            about.isTrue("access-restricted-item") -> throw Refusal(PostProblem.Private)

            answer.isTrue("nodownload") || "stream_only" in about.texts("collection") ->
                throw Refusal(PostProblem.DownloadsOff)
        }
        val (kept, open) = answer.objects("files").filter(::isMedia).partition { it.isTrue("private") }
        if (open.isEmpty() && kept.isNotEmpty()) throw Refusal(PostProblem.DownloadsOff)
        val files = open.filter { it.text("name") == wanted }.ifEmpty { open }
            // What was uploaded comes before what the archive has made from it.
            .sortedBy { if (it.text("source") == "original") 0 else 1 }
        return Resolution.Items(
            items = files.take(MAX_ITEMS).mapNotNull { item(it, id) }.withoutSuggestions(),
            post = Post(
                title = PostText.line(about.texts("title").firstOrNull()),
                author = PostText.line(about.texts("creator").joinToString("; ")),
                licence = PostText.licence(about.text("licenseurl") ?: about.text("rights")),
                hasMore = files.size > MAX_ITEMS
            )
        )
    }

    private fun isMedia(file: JSONObject): Boolean = usable(file.text("name")?.let(FileFormat::fromName)) &&
        file.text("source") != "metadata" && file.text("format") !in extras

    private fun item(file: JSONObject, id: String): RemoteItem? {
        val path = file.getString("name")
        val address = web.at(HOST).addPathSegment("download").addPathSegment(id)
        path.split('/').forEach(address::addPathSegment)
        val name = path.substringAfterLast('/')
        return address.build().toLink()?.let {
            RemoteItem(
                link = it,
                name = name,
                size = file.text("size")?.toLongOrNull(),
                mimeType = FileFormat.fromName(name)?.mimeType,
                label = PostText.line(file.texts("title").firstOrNull())
            )
        }
    }

    /** Written as a text in most places. */
    private fun JSONObject.isTrue(name: String) = text(name).equals("true", ignoreCase = true)

    private companion object {
        const val HOST = "archive.org"
        val hosts = setOf(HOST, "www.archive.org")
        val pages = setOf("details", "download", "embed", "stream")
        val item = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,99}")

        /** Small pictures that the archive makes for its own pages. */
        val extras = setOf("Thumbnail", "JPEG Thumb", "Item Tile", "Item Image", "Spectrogram", "Metadata")
    }
}
