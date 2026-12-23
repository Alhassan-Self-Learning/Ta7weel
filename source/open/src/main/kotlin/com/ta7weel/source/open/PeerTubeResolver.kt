package com.ta7weel.source.open

import com.ta7weel.core.model.FileFormat
import com.ta7weel.source.api.Link
import com.ta7weel.source.api.Post
import com.ta7weel.source.api.PostProblem
import com.ta7weel.source.api.RemoteItem
import com.ta7weel.source.api.Resolution
import org.json.JSONObject

/**
 * Videos on every PeerTube server. See https://docs.joinpeertube.org/api-rest-reference.html.
 *
 * The author decides whether a video may be downloaded. The server says so only in its description of the video, and
 * plays the files all the same. So an address of a file is not accepted in place of the page.
 */
internal class PeerTubeResolver(private val web: OpenWeb, private val isListed: (String, Link) -> Boolean) :
    OpenResolver("peertube") {
    override fun matches(link: Link) = videoId(link) != null || file.matches(link.path)

    private fun videoId(link: Link) =
        (page.matchEntire(link.path) ?: stream.matchEntire(link.path))?.groupValues?.get(1)

    override suspend fun ask(link: Link, allowHttp: Boolean): Resolution {
        if (!isListed(id, link) && web.software(link.host) != "peertube") return Resolution.NotHere
        val uuid = videoId(link) ?: throw Refusal(PostProblem.NeedsPage)
        val copy = video(link.host, uuid)
        val home = copy.text("url")?.let(Link::parse)?.host
        // Servers show each other's videos. Only the one it was uploaded to has the files and the last word.
        return if (copy.optBoolean("isLocal", true) || home == null || home == link.host) {
            read(copy, link.host)
        } else {
            read(video(home, copy.getString("uuid")), home)
        }
    }

    private suspend fun video(host: String, id: String) =
        web.json(web.at(host).encodedPath("/api/v1/videos/").addPathSegment(id).build())

    private fun read(video: JSONObject, host: String): Resolution {
        when {
            video.number("privacy") !in setOf(PUBLIC, UNLISTED) -> throw Refusal(PostProblem.Private)

            // Whatever is not clearly allowed is not allowed.
            !video.optBoolean("downloadEnabled", false) -> throw Refusal(PostProblem.DownloadsOff)

            video.optBoolean("isLive") -> throw Refusal(PostProblem.Live)
        }
        val account = video.optJSONObject("account")
        val title = PostText.line(video.text("name"))
        val versions = versions(video, host)
        val best = versions.firstOrNull { it.height in 1..MAX_SUGGESTED } ?: versions.lastOrNull()
        return Resolution.Items(
            items = versions.mapNotNull { version ->
                val format = if (version.height == 0) FileFormat.M4a else FileFormat.Mp4
                val extension = PostText.extension(version.file, null, format).takeIf { version.height > 0 }
                val name = listOfNotNull(title, version.label.takeIf { version.height > 0 }).joinToString(" ")
                Link.parse(version.address)?.let { address ->
                    RemoteItem(
                        link = address,
                        name = "$name.${extension ?: format.extension}",
                        size = version.size,
                        mimeType = format.mimeType,
                        label = version.label,
                        isSuggested = version == best
                    )
                }
            },
            post = Post(
                title = title,
                author = PostText.line(account?.text("displayName") ?: account?.text("name")),
                // Without a number, the label only says that it is unknown.
                licence = video.optJSONObject("licence")?.takeIf { !it.isNull("id") }?.text("label")
            ),
            onlyOne = true
        )
    }

    private class Version(
        val height: Int,
        val label: String,
        val size: Long?,
        /** The address to download, and the one of the file itself. */
        val address: String,
        val file: String
    )

    /** The largest first, and the sound alone at the end. */
    private fun versions(video: JSONObject, host: String): List<Version> {
        val files = video.objects("files") + video.objects("streamingPlaylists").flatMap { it.objects("files") }
        val (sounds, pictures) = files.filter { it.text("fileDownloadUrl") != null }.partition(::isSound)
        val (complete, silent) = pictures.distinctBy { it.number("resolution") to hasSound(it) }.partition(::hasSound)
        val sound = sounds.firstOrNull()
        val known = complete.map { it.number("resolution") }
        val joined = silent.filter { it.number("resolution") !in known }.map { picture ->
            if (sound == null) version(picture) else together(video, picture, sound, host)
        }
        return (complete.map(::version) + joined).sortedByDescending { it.height } +
            listOfNotNull(sound?.let(::version))
    }

    private fun version(file: JSONObject) = Version(
        height = if (isSound(file)) 0 else file.number("resolution"),
        label = file.optJSONObject("resolution")?.text("label").orEmpty(),
        size = file.optLong("size").takeIf { it > 0 },
        address = file.getString("fileDownloadUrl"),
        file = file.text("fileUrl").orEmpty()
    )

    /** Newer servers keep the sound apart, and put both into one file on request. */
    private fun together(video: JSONObject, picture: JSONObject, sound: JSONObject, host: String): Version {
        val address = web.at(host).encodedPath("/download/videos/generate/").addPathSegment(video.getString("id"))
        listOf(picture, sound).forEach { address.addQueryParameter("videoFileIds", it.getString("id")) }
        return Version(
            height = picture.number("resolution"),
            label = picture.optJSONObject("resolution")?.text("label").orEmpty(),
            // Only nearly right, because the two are packed again.
            size = null,
            address = address.build().toString(),
            file = ""
        )
    }

    // Older servers do not say what is in a file. There, everything has both, and the sound alone has no height.
    private fun isSound(file: JSONObject) = !file.optBoolean("hasVideo", true) || file.number("resolution") == 0

    private fun hasSound(file: JSONObject) = file.optBoolean("hasAudio", true)

    private fun JSONObject.number(name: String): Int = optJSONObject(name)?.optInt("id", -1) ?: -1

    private companion object {
        const val PUBLIC = 1
        const val UNLISTED = 2
        const val MAX_SUGGESTED = 1080
        const val UUID = "[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}"

        /** Also in the short form. Something can follow after a semicolon. */
        val page = Regex("/(?:w|videos/watch|videos/embed)/($UUID|[1-9A-HJ-NP-Za-km-z]{22})(?:;.*)?/?")
        val stream = Regex("/static/streaming-playlists/hls/(?:private/)?($UUID)/.+")
        val file = Regex("/(?:static|download)/(?:web-videos|webseed|videos|streaming-playlists)/.+")
    }
}
