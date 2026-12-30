package com.ta7weel.source.social

import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.network.WebProblem
import com.ta7weel.source.api.Link
import com.ta7weel.source.api.OpenSource
import com.ta7weel.source.api.Post
import com.ta7weel.source.api.PostProblem
import com.ta7weel.source.api.RemoteItem
import com.ta7weel.source.api.Resolution
import java.io.IOException
import org.json.JSONException
import org.json.JSONObject

/** Shows the versions of a video, or the parts of a post with several. */
internal class SocialSource(private val platform: SocialPlatform, private val downloads: SocialDownloads) :
    OpenSource {
    override val id = platform.id

    override fun matches(link: Link) = platform.matches(link)

    override suspend fun resolve(link: Link, allowHttp: Boolean): Resolution = try {
        if (downloads.isHere) {
            read(downloads.look(platform, link.address), link)
        } else {
            Resolution.Refused(PostProblem.OtherPhone)
        }
    } catch (e: SocialProblem) {
        explain(e)
    } catch (e: JSONException) {
        throw WebProblem(ErrorCode.ServerProblem, "Not the answer that was agreed on", cause = e)
    } catch (e: IOException) {
        throw e as? WebProblem ?: WebProblem(ErrorCode.ServerProblem, e.message.orEmpty(), cause = e)
    }

    private fun explain(problem: SocialProblem): Resolution = when (problem.kind) {
        SocialProblem.Kind.Busy -> Resolution.Refused(PostProblem.Busy)

        SocialProblem.Kind.Protected -> Resolution.Refused(PostProblem.Protected)

        SocialProblem.Kind.Live -> Resolution.Refused(PostProblem.Live)

        SocialProblem.Kind.Empty -> Resolution.Refused(PostProblem.NoMedia)

        SocialProblem.Kind.Country -> Resolution.Refused(PostProblem.OtherCountry)

        SocialProblem.Kind.Private -> Resolution.Refused(PostProblem.Private)

        SocialProblem.Kind.Gone -> Resolution.Refused(PostProblem.Gone)

        SocialProblem.Kind.Several -> Resolution.NotHere

        SocialProblem.Kind.Broken -> Resolution.Refused(PostProblem.NotUnderstood)

        SocialProblem.Kind.Elsewhere, SocialProblem.Kind.Refused ->
            Resolution.Unsupported(ErrorCode.RestrictedPlatform)

        SocialProblem.Kind.Connection, SocialProblem.Kind.Full, SocialProblem.Kind.Ended ->
            throw WebProblem(ErrorCode.ServerProblem, problem.message.orEmpty(), canRetry = true, cause = problem)
    }

    private fun read(answer: JSONObject, link: Link): Resolution {
        val list = answer.getJSONArray("items")
        val parts = (0 until list.length()).map(list::getJSONObject)
        val post = Post(
            title = answer.line("title"),
            author = answer.line("author"),
            licence = answer.line("licence"),
            hasMore = answer.optBoolean("more")
        )
        val single = parts.singleOrNull()
        val items = if (single != null) {
            versions(single, link, post.title)
        } else {
            parts.mapIndexed { index, part -> best(part, link, "${post.title ?: platform.name} ${index + 1}") }
        }
        return Resolution.Items(items, post, onlyOne = single != null && items.size > 1)
    }

    /** The largest first, and the sound alone at the end. */
    private fun versions(part: JSONObject, link: Link, title: String?): List<RemoteItem> {
        val name = title ?: platform.name
        val pictures = pictures(part)
        val suggested = pictures.firstOrNull { it.lines in 1..MOST_SUGGESTED } ?: pictures.lastOrNull()
        val preview = part.line("thumbnail")?.let(Link::parse)
        val videos = pictures.map {
            item(link, part, "${it.lines}", name, FileFormat.Mp4, it.size).copy(
                label = if (it.lines > 0) "${it.lines}p" else null,
                preview = preview,
                isSuggested = it == suggested
            )
        }
        val sound = sound(part, link, name)?.copy(isSuggested = videos.isEmpty())
        return videos + listOfNotNull(sound, photo(part, link, name))
    }

    private fun sound(part: JSONObject, link: Link, name: String): RemoteItem? {
        val sound = part.optJSONObject("sound") ?: return null
        if (!platform.isMusic) return item(link, part, PostChoice.SOUND, name, FileFormat.M4a, sound.size())
        val cover = part.line("thumbnail")?.let(Link::parse)
        if (sound.optString("ext") == FileFormat.Mp3.extension) {
            return item(link, part, PostChoice.SOUND, name, FileFormat.Mp3, sound.size()).copy(preview = cover)
        }
        // How large the MP3 gets is not known before it is made.
        return item(link, part, PostChoice.SOUND, name, FileFormat.M4a, null)
            .copy(preview = cover, savedAs = FileFormat.Mp3)
    }

    /** In a post with several parts each one comes in its best usual version, because the choice is which ones. */
    private fun best(part: JSONObject, link: Link, name: String): RemoteItem = photo(part, link, name)
        ?: pictures(part).let { all ->
            val version = all.firstOrNull { it.lines in 1..MOST_SUGGESTED } ?: all.lastOrNull()
            if (version == null) {
                item(link, part, PostChoice.SOUND, name, FileFormat.M4a, part.optJSONObject("sound")?.size())
            } else {
                item(link, part, "${version.lines}", name, FileFormat.Mp4, version.size)
                    .copy(preview = part.line("thumbnail")?.let(Link::parse))
            }
        }

    private fun photo(part: JSONObject, link: Link, name: String): RemoteItem? {
        val format = part.line("photo")?.let { FileFormat.fromName("photo.$it") } ?: return null
        return item(link, part, PostChoice.PHOTO, name, format, null)
            .copy(preview = part.line("thumbnail")?.let(Link::parse))
    }

    /** All of them have the address of the post. The ones of the files are only good for a while. */
    private fun item(link: Link, part: JSONObject, wanted: String, name: String, format: FileFormat, size: Long?) =
        RemoteItem(
            link = link,
            name = "$name.${format.extension}",
            size = size,
            mimeType = format.mimeType,
            choice = PostChoice(part.getInt("place"), wanted).toString()
        )

    private class Version(val lines: Int, val size: Long?)

    private fun pictures(part: JSONObject): List<Version> {
        val list = part.getJSONArray("versions")
        return (0 until list.length()).map(list::getJSONObject).map { Version(it.getInt("lines"), it.size()) }
    }

    private fun JSONObject.size(): Long? = optLong("size").takeIf { it > 0 }

    /** Written by others, so it may hold anything. A name of a file and a title are one line. */
    private fun JSONObject.line(name: String): String? = if (isNull(name)) {
        null
    } else {
        getString(name).replace(controls, " ").replace(spaces, " ").trim().ifEmpty { null }
    }

    private companion object {
        const val MOST_SUGGESTED = 1080
        val controls = Regex("[\\p{Cc}\\p{Zl}\\p{Zp}\\u202A-\\u202E\\u2066-\\u2069]")
        val spaces = Regex("\\s+")
    }
}
