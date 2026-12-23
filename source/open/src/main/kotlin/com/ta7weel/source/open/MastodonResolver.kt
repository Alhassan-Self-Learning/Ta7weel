package com.ta7weel.source.open

import com.ta7weel.core.model.FileFormat
import com.ta7weel.source.api.Link
import com.ta7weel.source.api.Post
import com.ta7weel.source.api.PostProblem
import com.ta7weel.source.api.RemoteItem
import com.ta7weel.source.api.Resolution
import org.json.JSONObject

/** Posts on every Mastodon server. See https://docs.joinmastodon.org/methods/statuses/#get. */
internal class MastodonResolver(private val web: OpenWeb, private val isListed: (String, Link) -> Boolean) :
    OpenResolver("mastodon") {
    override fun matches(link: Link) = postId(link) != null

    private fun postId(link: Link) = address.matchEntire(link.path)?.groupValues?.get(1)

    override suspend fun ask(link: Link, allowHttp: Boolean): Resolution {
        val number = postId(link) ?: return Resolution.NotHere
        if (!isListed(id, link) && web.software(link.host) !in programs) return Resolution.NotHere
        val status = web.json(web.at(link.host).encodedPath("/api/v1/statuses/$number").build())
        // Without signing in, anything else should not be here at all.
        if (status.text("visibility") !in open) throw Refusal(PostProblem.Private)
        val post = status.optJSONObject("reblog") ?: status
        val account = post.optJSONObject("account")
        val name = PostText.line(account?.text("display_name")) ?: account?.text("username")
        val warning = PostText.line(post.text("spoiler_text"))
        val text = warning ?: PostText.fromHtml(post.text("content"))
        val media = post.objects("media_attachments")
        val isHidden = post.optBoolean("sensitive")
        return Resolution.Items(
            items = media.mapIndexedNotNull { index, entry ->
                item(entry, PostText.fileName(name, text, index, media.size, ending(entry)), isHidden)
            },
            post = Post(text, account?.let { fullName(name, it, link.host) }, licence = null)
        )
    }

    private fun item(media: JSONObject, name: String, isHidden: Boolean): RemoteItem? {
        val file = address(media)?.let(Link::parse) ?: return null
        return RemoteItem(
            link = file,
            name = name,
            size = null,
            mimeType = FileFormat.fromName(name)?.mimeType,
            label = PostText.line(media.text("description")),
            // Shown only after a tap on Mastodon itself, so not here either.
            preview = media.text("preview_url")?.takeIf { !isHidden }?.let(Link::parse)
        )
    }

    /** A server that does not keep copies of other servers' media only knows where it came from. */
    private fun address(media: JSONObject) = media.text("url") ?: media.text("remote_url")

    private fun ending(media: JSONObject): String {
        val usual = when (media.text("type")) {
            "video", "gifv" -> FileFormat.Mp4
            "audio" -> FileFormat.Mp3
            else -> FileFormat.Jpeg
        }
        return PostText.extension(address(media).orEmpty(), null, usual)
    }

    private fun fullName(name: String?, account: JSONObject, host: String): String? {
        val address = account.text("acct") ?: return name
        return listOfNotNull(name, "(@${if ('@' in address) address else "$address@$host"})").joinToString(" ")
    }

    private companion object {
        val address = Regex(
            "/(?:(?:web|deck)/)?(?:@[^/]+|(?:ap/)?users/[^/]+/statuses|(?<=/web/)statuses)/(\\d{1,30})(?:/embed)?/?"
        )
        val programs = setOf("mastodon", "hometown")
        val open = setOf("public", "unlisted")
    }
}
