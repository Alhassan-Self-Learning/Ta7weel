package com.ta7weel.source.open

import com.ta7weel.core.model.FileFormat
import com.ta7weel.source.api.Link
import com.ta7weel.source.api.Post
import com.ta7weel.source.api.PostProblem
import com.ta7weel.source.api.RemoteItem
import com.ta7weel.source.api.Resolution
import org.json.JSONObject

/** Posts on Bluesky. See https://docs.bsky.app/docs/api/app-bsky-feed-get-posts. */
internal class BlueskyResolver(private val web: OpenWeb) : OpenResolver("bluesky") {
    override fun matches(link: Link) = link.host in hosts && address.matches(link.path)

    private fun call(name: String) = web.at(API).encodedPath("/xrpc/$name")

    override suspend fun ask(link: Link, allowHttp: Boolean): Resolution {
        val (writer, key) = address.matchEntire(link.path)?.destructured ?: return Resolution.NotHere
        val writerId = link.url?.pathSegments?.get(1)?.takeIf { it.startsWith("did:") } ?: idOf(writer)
        val question = call("app.bsky.feed.getPosts")
            .addQueryParameter("uris", "at://$writerId/app.bsky.feed.post/$key").build()
        val post = web.json(question).objects("posts").firstOrNull() ?: throw Refusal(PostProblem.Gone)
        val author = post.optJSONObject("author")
        val labels = labels(post) + author?.let(::labels).orEmpty()
        when {
            labels.any { it in removed } -> throw Refusal(PostProblem.Gone)

            // The author wants only people with an account to see their posts. Ta7weel has none.
            MEMBERS_ONLY in labels -> throw Refusal(PostProblem.Private)
        }
        val handle = author?.text("handle")
        val name = PostText.line(author?.text("displayName")) ?: handle
        val text = PostText.line(post.optJSONObject("record")?.text("text"))
        val media = post.optJSONObject("embed")?.let(::media).orEmpty()
        return Resolution.Items(
            items = media.mapIndexedNotNull { index, entry ->
                item(entry, PostText.fileName(name, text, index, media.size, entry.format.extension), labels)
            },
            post = Post(text, handle?.let { "$name (@$it)" } ?: name, licence = null)
        )
    }

    private suspend fun idOf(handle: String): String =
        web.json(call("com.atproto.identity.resolveHandle").addEncodedQueryParameter("handle", handle).build())
            .getString("did")

    private fun labels(owner: JSONObject): Set<String> =
        owner.objects("labels").filterNot { it.optBoolean("neg") }.mapNotNull { it.text("val") }.toSet()

    private class Media(val format: FileFormat, val address: String?, val preview: String?, val description: String?)

    private fun media(embed: JSONObject): List<Media> = when (embed.text("\$type")) {
        "app.bsky.embed.images#view" -> embed.objects("images").map { picture(it, "thumb") }

        "app.bsky.embed.gallery#view" -> embed.objects("items")
            .filter { it.text("\$type")?.endsWith("#viewImage") == true }
            .map { picture(it, "thumbnail") }

        "app.bsky.embed.video#view" -> listOf(
            Media(FileFormat.Mp4, embed.text("playlist"), embed.text("thumbnail"), embed.text("alt"))
        )

        // A post that quotes another one. What the other one shows belongs to its own author.
        "app.bsky.embed.recordWithMedia#view" -> embed.optJSONObject("media")?.let(::media).orEmpty()

        else -> emptyList()
    }

    private fun picture(view: JSONObject, preview: String) =
        Media(FileFormat.Jpeg, view.text("fullsize"), view.text(preview), view.text("alt"))

    private fun item(media: Media, name: String, labels: Set<String>): RemoteItem? {
        val file = media.address?.let(Link::parse) ?: return null
        return RemoteItem(
            link = file,
            name = name,
            size = null,
            mimeType = media.format.mimeType,
            label = PostText.line(media.description),
            preview = media.preview?.takeIf { labels.none(covered::contains) }?.let(Link::parse)
        )
    }

    private companion object {
        /** Bluesky's own server for apps without an account. */
        const val API = "public.api.bsky.app"
        const val MEMBERS_ONLY = "!no-unauthenticated"
        val removed = setOf("!hide", "!takedown")

        /** Bluesky covers pictures with these labels until they are tapped. */
        val covered = setOf("!warn", "porn", "sexual", "nudity", "graphic-media", "gore")
        val hosts = setOf("bsky.app", "www.bsky.app")
        val address = Regex("/profile/([^/]+)/post/([A-Za-z0-9._:~-]+)(?:/.*)?")
    }
}
