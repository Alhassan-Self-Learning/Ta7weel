package com.ta7weel.source.social

import android.content.Context
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.network.WebClient
import com.ta7weel.core.network.WebProblem
import com.ta7weel.source.api.OpenSource
import java.io.File
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Downloads from Instagram, SoundCloud, TikTok, X and YouTube, which have no documented interface for that. See
 * docs/decisions/0022 and 0023. Create it once for the whole app.
 */
class SocialDownloads internal constructor(
    private val program: FetchProgram,
    private val ytDlp: YtDlp,
    /** Whether yt-dlp may look for a newer version of itself. */
    private val mayUpdate: suspend () -> Boolean,
    private val background: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis
) {
    val sources: List<OpenSource> = SocialPlatform.entries.map { SocialSource(it, this) }

    /** False on phones with 32 bits. Links to posts then lead to the platform's own app. */
    internal val isHere: Boolean get() = program.isHere

    suspend fun version(): String = ytDlp.version()

    /**
     * Gets a newer yt-dlp when there is one. Returns whether there was.
     *
     * @throws WebProblem when its site does not answer.
     */
    suspend fun update(): Boolean {
        ytDlp.lastAsked = now()
        return ytDlp.update()
    }

    /**
     * Saves the files of one choice in [folder], and returns them. An earlier run in the same folder is continued.
     *
     * @throws SocialProblem when the platform gives nothing, now or at all.
     */
    suspend fun fetch(
        platform: SocialPlatform,
        address: String,
        choice: PostChoice,
        folder: File,
        onProgress: (done: Long, total: Long?) -> Unit
    ): List<FetchedFile> {
        val order = order("fetch", platform, address)
            .put("place", choice.place)
            .put("wanted", choice.wanted)
            .put("folder", folder.path)
        val answer = try {
            ask(order) { event ->
                if (event.optString("event") == "progress") onProgress(event.optLong("done"), event.positive("total"))
            }
        } catch (e: ProgramDied) {
            // Android ends programs of apps in the background now and then. The files are still there.
            throw SocialProblem(SocialProblem.Kind.Ended, e.message.orEmpty())
        }
        val files = answer.getJSONArray("files")
        return (0 until files.length()).map { place ->
            val entry = files.getJSONObject(place)
            val file = File(entry.getString("file"))
            check(file.parentFile == folder) { "A file outside of its folder" }
            FetchedFile(file, FetchedFile.Kind.of(entry.getString("kind")), isPlain = entry.optBoolean("plain"))
        }
    }

    internal suspend fun look(platform: SocialPlatform, address: String): JSONObject =
        ask(order("look", platform, address)).also { checkNowAndThen() }

    private fun order(task: String, platform: SocialPlatform, address: String) =
        JSONObject().put("task", task).put("site", platform.id).put("url", address)

    /** When yt-dlp does not understand a site any more, a newer one often does. */
    private suspend fun ask(order: JSONObject, onEvent: (JSONObject) -> Unit = {}): JSONObject = try {
        once(order, onEvent)
    } catch (e: SocialProblem) {
        if (e.kind != SocialProblem.Kind.Broken || !hasFoundUpdate()) throw e
        once(order, onEvent)
    }

    private suspend fun once(order: JSONObject, onEvent: (JSONObject) -> Unit): JSONObject {
        val answer = program.run(order, ytDlp.folder(), onEvent)
        if (answer.optString("event") != "problem") return answer
        throw SocialProblem(SocialProblem.Kind.of(answer.optString("kind")), answer.optString("text"))
    }

    private suspend fun hasFoundUpdate(): Boolean {
        if (hasAskedWithin(SOON) || !mayUpdate()) return false
        return try {
            update()
        } catch (_: IOException) {
            // No connection or no space. The present version stays.
            false
        }
    }

    /** A time that is still to come is no time to wait for. The clock of the phone was wrong then. */
    private fun hasAskedWithin(time: Duration): Boolean = now() - ytDlp.lastAsked in 0 until time.inWholeMilliseconds

    /** After the answer, so that nobody waits for it. */
    private fun checkNowAndThen() {
        if (hasAskedWithin(OFTEN)) return
        background.launch {
            try {
                if (mayUpdate()) update()
            } catch (_: IOException) {
                // Next time. The present version stays.
            }
        }
    }

    companion object {
        private val OFTEN = 24.hours
        private val SOON = 1.hours

        fun create(context: Context, web: WebClient, mayUpdate: suspend () -> Boolean): SocialDownloads {
            val program = PythonProgram(context, web::tunnel)
            val ytDlp = YtDlp(context, web) { folder ->
                val answer = program.run(JSONObject().put("task", "check"), folder)
                answer.optString("version").ifEmpty { null }
            }
            return SocialDownloads(program, ytDlp, mayUpdate, CoroutineScope(SupervisorJob() + Dispatchers.IO))
        }

        private fun JSONObject.positive(name: String): Long? = optLong(name).takeIf { it > 0 }
    }
}

/** What to load from a post: which of its parts, and in which version. */
data class PostChoice(
    val place: Int,
    /** `sound`, `photo`, or the number of lines a video may have at most. */
    val wanted: String
) {
    override fun toString() = "$place/$wanted"

    companion object {
        const val SOUND = "sound"
        const val PHOTO = "photo"
        private val pattern = Regex("(\\d{1,3})/(sound|photo|\\d{1,5})")

        /** Null when [text] was not written by [toString]. */
        fun parse(text: String): PostChoice? =
            pattern.matchEntire(text)?.let { PostChoice(it.groupValues[1].toInt(), it.groupValues[2]) }
    }
}

class FetchedFile(
    val file: File,
    val kind: Kind,
    /** The file is as the site keeps it. Otherwise it was put together from parts, and needs to be packed again. */
    val isPlain: Boolean
) {
    enum class Kind {
        Picture,
        Sound,

        /** Picture and sound in one. */
        Complete,
        Photo
        ;

        internal companion object {
            fun of(name: String) = entries.first { it.name.equals(name, ignoreCase = true) }
        }
    }
}

/** Why a platform gave nothing. [message] is what yt-dlp said, and is not for the user. */
class SocialProblem(val kind: Kind, message: String) : Exception(message) {
    enum class Kind {
        Busy,
        Protected,
        Live,
        Empty,
        Country,
        Private,
        Gone,

        /** The post only leads to another site. */
        Elsewhere,

        /** A short link leads to a list or a person, and not to one post. */
        Several,

        /** The way to it leads to a place where Ta7weel never goes. */
        Refused,
        Connection,
        Full,

        /** The program is gone, and nobody knows why. */
        Ended,

        /** The site has changed, and yt-dlp does not understand it any more. */
        Broken
        ;

        internal companion object {
            fun of(name: String) = entries.find { it.name.equals(name, ignoreCase = true) } ?: Broken
        }
    }

    /** What an entry in Activity says about it. */
    val code: ErrorCode
        get() = when (kind) {
            Kind.Protected -> ErrorCode.ProtectedStream
            Kind.Live -> ErrorCode.LiveStream
            Kind.Private -> ErrorCode.SignInNeeded
            Kind.Empty, Kind.Country, Kind.Gone, Kind.Several -> ErrorCode.LinkExpired
            Kind.Elsewhere, Kind.Refused -> ErrorCode.RestrictedPlatform
            Kind.Full -> ErrorCode.NotEnoughSpace
            Kind.Busy, Kind.Connection, Kind.Broken -> ErrorCode.ServerProblem
            Kind.Ended -> ErrorCode.Unknown
        }
}
