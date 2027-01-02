package com.ta7weel.engine.download

import android.net.Uri
import android.util.Xml
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.StreamKey
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.dash.manifest.AdaptationSet
import androidx.media3.exoplayer.dash.manifest.DashManifest
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.ErrorCode
import java.util.concurrent.CancellationException
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException

/** One quality of a stream. [keys] names its parts for Media3. No keys means that there is only one quality. */
@OptIn(UnstableApi::class)
internal class StreamPlan(val keys: List<StreamKey>, val durationMs: Long)

/** The text of a list, and the address it finally came from. */
internal class StreamList(val address: Uri, val text: String) {
    fun stream() = text.encodeToByteArray().inputStream()
}

/**
 * Reads the lists of a stream, and stops at any sign of encryption before a part of the stream is asked for.
 *
 * It looks at the text itself. A parser leaves out the kinds of protection that it does not know.
 */
@OptIn(UnstableApi::class)
internal class StreamPlanner(private val side: Int? = null, private val read: (Uri) -> StreamList) {
    fun plan(kind: StreamKind, address: Uri): StreamPlan = try {
        when (kind) {
            StreamKind.Hls -> planHls(readChecked(address))
            StreamKind.Dash -> planDash(readChecked(address))
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: RuntimeException) {
        // Media3 trusts that a number is where a number should be.
        throw damaged(e)
    } catch (e: StackOverflowError) {
        throw damaged(e)
    }

    private fun damaged(cause: Throwable?) =
        FileProblem(ErrorCode.DamagedFile, "The list of the stream cannot be understood", cause)

    private fun readChecked(address: Uri): StreamList = read(address).also {
        if (isProtected(it.text)) throw FileProblem(ErrorCode.ProtectedStream, "The stream is encrypted")
    }

    private fun planHls(first: StreamList): StreamPlan {
        val playlist = HlsPlaylistParser().parse(first.address, first.stream())
        if (playlist !is HlsMultivariantPlaylist) {
            return StreamPlan(emptyList(), durationOf(playlist as HlsMediaPlaylist))
        }
        val variants = playlist.variants
        val best = bestOf(variants.map { it.format }) ?: throw unsupported("No quality to choose")
        val sounds = playlist.audios.withIndex().filter { it.value.groupId == variants[best].audioGroupId }
        val sound =
            sounds.find { it.value.format.selectionFlags and C.SELECTION_FLAG_DEFAULT != 0 } ?: sounds.firstOrNull()
        val lists = buildList {
            add(variants[best].url to StreamKey(HlsMultivariantPlaylist.GROUP_INDEX_VARIANT, best))
            // Without an address, the sound is in the same parts as the picture.
            sound?.value?.url?.let { add(it to StreamKey(HlsMultivariantPlaylist.GROUP_INDEX_AUDIO, sound.index)) }
        }
        val durations = lists.map { (address, _) ->
            val list = readChecked(address)
            durationOf(HlsPlaylistParser(playlist, null).parse(list.address, list.stream()) as HlsMediaPlaylist)
        }
        return StreamPlan(lists.map { it.second }, durations.max())
    }

    private fun durationOf(playlist: HlsMediaPlaylist): Long {
        if (!playlist.hasEndTag) throw FileProblem(ErrorCode.LiveStream, "The stream has no end yet")
        if (playlist.segments.isEmpty()) throw unsupported("The stream is empty")
        return playlist.durationUs / 1000
    }

    private fun planDash(list: StreamList): StreamPlan {
        requireEnd(list)
        val manifest: DashManifest = DashManifestParser().parse(list.address, list.stream())
        if (manifest.dynamic) throw FileProblem(ErrorCode.LiveStream, "The stream has no end yet")
        if (manifest.periodCount != 1) throw unsupported("${manifest.periodCount} periods")
        val sets = manifest.getPeriod(0).adaptationSets.withIndex().filterNot { isForFastForward(it.value) }
        val keys = listOf(C.TRACK_TYPE_VIDEO, C.TRACK_TYPE_AUDIO).mapNotNull { type ->
            val choices = sets.filter { it.value.type == type }.let { all ->
                // The first set is the main one. Others are other languages, or the same in another codec.
                if (type == C.TRACK_TYPE_AUDIO) all.take(1) else all
            }.flatMap { (index, set) ->
                set.representations.indices.map { StreamKey(0, index, it) to set.representations[it].format }
            }
            bestOf(choices.map { it.second })?.let { choices[it].first }
        }
        if (keys.isEmpty()) throw unsupported("No quality to choose")
        return StreamPlan(keys, manifest.getPeriodDurationMs(0))
    }

    /** Media3 looks for the end of each element, and never stops looking when the list was cut off before it. */
    private fun requireEnd(list: StreamList) {
        val xml = Xml.newPullParser()
        try {
            xml.setInput(list.stream(), null)
            do {
                val event = xml.next()
            } while (event != XmlPullParser.END_DOCUMENT)
        } catch (e: XmlPullParserException) {
            throw damaged(e)
        }
        if (xml.depth > 0) throw damaged(null)
    }

    private fun isForFastForward(set: AdaptationSet) =
        (set.essentialProperties + set.supplementalProperties).any { "trickmode" in it.schemeIdUri }

    /** The sharpest one that is asked for, or up to 1080p, in the codec that most phones can play. */
    private fun bestOf(formats: List<Format>): Int? {
        val pictures = formats.indices.filter { hasPicture(formats[it]) }
        return pictures.ifEmpty { formats.indices.toList() }.maxWithOrNull(
            compareBy<Int> { index -> shortSide(formats[index]).let { if (it <= (side ?: USUAL_SIDE)) it else -it } }
                .thenBy { codecRank(formats[it]) }
                .thenBy { formats[it].bitrate }
        )
    }

    private fun hasPicture(format: Format) = format.height > 0 ||
        MimeTypes.isVideo(format.sampleMimeType) || MimeTypes.getVideoMediaMimeType(format.codecs) != null

    private fun shortSide(format: Format) =
        if (format.width > 0 && format.height > 0) minOf(format.width, format.height) else format.height

    private fun codecRank(format: Format): Int {
        val video = format.sampleMimeType?.takeIf(MimeTypes::isVideo) ?: MimeTypes.getVideoMediaMimeType(format.codecs)
        val audio = format.sampleMimeType?.takeIf(MimeTypes::isAudio) ?: MimeTypes.getAudioMediaMimeType(format.codecs)
        return when (video ?: audio) {
            MimeTypes.VIDEO_H264, MimeTypes.AUDIO_AAC -> 2
            MimeTypes.VIDEO_H265 -> 1
            else -> 0
        }
    }

    private fun unsupported(why: String) = FileProblem(ErrorCode.UnsupportedFormat, why)

    companion object {
        private const val USUAL_SIDE = 1080

        /** What Media3 takes for a key. It skips every sign in front that shows nothing, and cares for no colon. */
        private val key =
            Regex("^[\\x00-\\x09\\x0B\\x0C\\x0E-\\x20]*+#EXT-X-(?:SESSION-)?KEY(.*)$", RegexOption.MULTILINE)
        private val method = Regex("METHOD=([^,]*)")
        private val dashProtection = Regex("<(?:[\\w.-]+:)?(?:ContentProtection|SegmentEncryption|CryptoPeriod)\\b")

        fun isProtected(text: String): Boolean =
            key.findAll(text).any { !isOpen(it.groupValues[1]) } || dashProtection.containsMatchIn(text)

        /** Only when nothing in the line speaks of another method, also not inside of an address. */
        private fun isOpen(values: String): Boolean {
            val methods = method.findAll(values).map { it.groupValues[1].trim() }.toList()
            return methods.isNotEmpty() && methods.all { it == "NONE" }
        }
    }
}
