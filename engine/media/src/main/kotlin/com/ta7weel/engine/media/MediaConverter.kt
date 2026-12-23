package com.ta7weel.engine.media

import android.content.Context
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.ParserException
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.ExportException
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.files.isStorageFull
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.MediaKind
import com.ta7weel.core.model.ResultNote
import com.ta7weel.engine.api.Capability
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.ConvertRequest
import com.ta7weel.engine.api.Converter
import com.ta7weel.engine.api.EngineEvent
import com.ta7weel.engine.api.EngineId
import com.ta7weel.engine.api.Estimate
import com.ta7weel.engine.api.InputRef
import com.ta7weel.engine.api.MediaInfo
import com.ta7weel.engine.api.VideoCodec
import java.io.EOFException
import java.io.FileNotFoundException
import java.io.IOException
import java.io.RandomAccessFile
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

/** Converts video and sound with Media3 and the codecs of the phone. What can be copied is not encoded again. */
@OptIn(UnstableApi::class)
class MediaConverter internal constructor(context: Context, private val encoders: Encoders) : Converter {
    constructor(context: Context) : this(context, PhoneEncoders(context))

    private val reader = MediaReader(context)
    private val exporter = Exporter(context, encoders)
    private val samples = SampleWriter(context)

    override val id = EngineId.Media

    override suspend fun capabilities(): Set<Capability> = withContext(Dispatchers.Default) {
        val codecs = encoders.videoCodecs()
        buildSet {
            if (VideoCodec.H264 in codecs) add(Capability(id, FileFormat.Mp4, videos, videoCodecs = codecs))
            if (encoders.canWriteSound()) add(Capability(id, FileFormat.M4a, videos + sounds))
            add(Capability(id, FileFormat.Wav, videos + sounds))
        }
    }

    override suspend fun probe(input: InputRef): MediaInfo? = looking {
        reader.look(input.uri).run {
            MediaInfo(
                width = picture?.width ?: 0,
                height = picture?.height ?: 0,
                durationMs = durationUs?.div(1000),
                canTrim = canSeek,
                hasSound = sound != null,
                hdr = picture?.hdr == true
            )
        }
    }

    override suspend fun estimate(input: InputRef, target: FileFormat, options: ConversionOptions): Estimate? =
        looking { planFor(input, reader.look(input.uri), target, options).estimate }

    /** Null when the file is damaged, or cannot become what was asked for. */
    private suspend fun <T> looking(block: suspend () -> T): T? = withContext(Dispatchers.IO) {
        try {
            block()
        } catch (_: IOException) {
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not look into a file: ${e.javaClass.name}")
            null
        }
    }

    private fun planFor(
        input: InputRef,
        contents: Contents,
        target: FileFormat,
        options: ConversionOptions
    ): MediaPlan {
        val planner = MediaPlanner(contents, target, options)
        val start = options.trim?.startMs ?: 0
        return planner.plan(if (planner.needsKeyframe) reader.keyframeFrom(input.uri, start * 1000) else null)
    }

    override fun convert(request: ConvertRequest): Flow<EngineEvent> = channelFlow {
        val end = try {
            Conversion(request) { send(EngineEvent.Progress(it)) }.run()
        } catch (e: CancellationException) {
            throw e
        } catch (e: ExportException) {
            Log.w(TAG, "Media3 failed with ${e.errorCodeName}", e.withoutNames())
            EngineEvent.Failed(codeOf(e), e.errorCodeName)
        } catch (e: IOException) {
            EngineEvent.Failed(codeOf(e), if (e is FileProblem) e.message.orEmpty() else e.javaClass.name)
        } catch (e: OutOfMemoryError) {
            EngineEvent.Failed(ErrorCode.TooLarge, e.javaClass.name)
        } catch (e: RuntimeException) {
            Log.w(TAG, "The conversion failed", e.withoutNames())
            EngineEvent.Failed(ErrorCode.Unknown, e.javaClass.name)
        }
        send(end)
    }.flowOn(Dispatchers.Default)

    private inner class Conversion(
        private val request: ConvertRequest,
        /** Media3 reports from a thread of its own. */
        private val report: suspend (Int) -> Unit
    ) {
        private val options = request.options
        private val source = request.input.uri

        suspend fun run(): EngineEvent.Output {
            val seen = reader.look(source)
            val contents = if (seen.durationUs != null) seen else seen.copy(durationUs = reader.measure(request.input))
            var plan = planFor(request.input, contents, request.target, options)
            if (plan.sound == SoundPlan.Samples) {
                samples.write(source, plan, request.output, report)
                return verified(contents, plan, null)
            }
            repeat(MOST_TRIES) {
                val note = export(contents, plan)
                val size = request.output.length()
                val limit = options.maxBytes ?: Long.MAX_VALUE
                if (size <= limit) {
                    if (request.target == FileFormat.M4a) nameAsSound()
                    return verified(contents, plan, note)
                }
                Log.i(TAG, "$size bytes are more than $limit")
                plan = MediaPlanner(contents, request.target, options).within(limit * limit / size)
            }
            throw FileProblem(ErrorCode.TooLarge, "No try was small enough")
        }

        /** Goes through the ways this phone may have, and returns what is worth knowing about the one that worked. */
        private suspend fun export(contents: Contents, plan: MediaPlan): ResultNote? {
            val steps = stepsFor(contents, plan)
            var index = 0
            var ownDecoder = false
            while (true) {
                val attempt = steps[index].first
                val way = steps[index].second.copy(ownDecoder = ownDecoder)
                try {
                    val result = exporter.export(source, contents, attempt, way, options, request.output, report)
                    val picture = attempt.picture as? PicturePlan.Encode ?: return way.note
                    val pixels = result.width.toLong() * result.height
                    val smaller = result.width > 0 && pixels < picture.width.toLong() * picture.height * 9 / 10
                    return way.note ?: ResultNote.SmallerPicture.takeIf { smaller }
                } catch (e: ExportException) {
                    if (!e.isAboutThePhone) throw e
                    Log.w(TAG, "$attempt with $way: ${e.errorCodeName}", e.withoutNames())
                    when {
                        // Only the decoder changes. What was asked for is still possible.
                        e.isAboutTheDecoder && !ownDecoder -> ownDecoder = true

                        e.isAboutTheDecoder && contents.picture?.hdr == true ->
                            throw FileProblem(ErrorCode.UnsupportedFormat, "Nothing here reads this HDR video", e)

                        e.isAboutTheDecoder || index == steps.lastIndex -> throw e

                        else -> index++
                    }
                }
            }
        }

        private suspend fun verified(contents: Contents, plan: MediaPlan, note: ResultNote?): EngineEvent.Output {
            val result = reader.look(Uri.fromFile(request.output))
            if ((result.picture != null) != (plan.picture != null) || (result.sound != null) != (plan.sound != null)) {
                throw FileProblem(ErrorCode.DamagedFile, "A track is missing from the result")
            }
            val length = result.durationUs ?: throw FileProblem(ErrorCode.DamagedFile, "The result has no length")
            if (!plan.durationUs.isCloseTo(length) && !isRealLength(contents, plan, length)) {
                throw FileProblem(ErrorCode.DamagedFile, "$length microseconds long instead of ${plan.durationUs}")
            }
            return EngineEvent.Output(
                result.picture?.width,
                result.picture?.height,
                length / 1000,
                note ?: changedBy(plan, result)
            )
        }

        /** Without an encoder for a format, Media3 takes another one and says nothing. */
        private fun changedBy(plan: MediaPlan, result: Contents): ResultNote? {
            val wanted = plan.picture as? PicturePlan.Encode ?: return null
            return when {
                wanted.keepHdr && result.picture?.hdr != true -> ResultNote.StandardColors
                wanted.codec != VideoCodec.H264 && result.picture?.codec == VideoCodec.H264 -> ResultNote.SavedAsH264
                else -> null
            }
        }

        /** A sound file without an index gives a guess, so its end is looked for. A video says how long it is. */
        private suspend fun isRealLength(contents: Contents, plan: MediaPlan, length: Long): Boolean {
            if (contents.picture != null || options.trim?.endMs != null) return false
            return (reader.measure(request.input) - plan.startUs).isCloseTo(length)
        }

        private fun Long?.isCloseTo(length: Long) =
            this != null && abs(this - length) <= maxOf(this / 100, MediaReader.US_PER_SECOND / 2)

        /** iPhones and players look at these four letters to tell a song from a video. */
        private fun nameAsSound() = RandomAccessFile(request.output, "rw").use {
            it.seek(BRAND_AT)
            it.write("M4A ".encodeToByteArray())
        }
    }

    private fun stepsFor(contents: Contents, plan: MediaPlan): List<Pair<MediaPlan, Way>> {
        val picture = plan.picture as? PicturePlan.Encode ?: return listOf(plan to Way())
        val standard = picture.copy(codec = VideoCodec.H264, keepHdr = false)
        val colors = when {
            contents.picture?.hdr != true -> listOf(Colors.Same)

            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                listOf(Colors.ByGraphics, Colors.ByDecoder, Colors.ByOwnEffect)

            else -> listOf(Colors.ByGraphics, Colors.ByOwnEffect)
        }
        return buildList {
            if (picture.keepHdr) add(plan to Way())
            if (picture.codec != VideoCodec.H264 && !picture.keepHdr) {
                colors.forEach { add(plan to Way(it)) }
            }
            val note = when {
                picture.keepHdr -> ResultNote.StandardColors
                picture.codec != VideoCodec.H264 -> ResultNote.SavedAsH264
                else -> null
            }
            val fallback = plan.copy(picture = standard.withMoreBitsThan(picture))
            colors.forEach { add(fallback to Way(it, note = note)) }
            add(fallback to Way(colors.last(), ownEncoder = true, note = note))
        }
    }

    /** H.264 needs more space for the same picture. With a limit on the size, the size counts. */
    private fun PicturePlan.Encode.withMoreBitsThan(first: PicturePlan.Encode) =
        if (first.codec == codec) this else copy(bitrate = bitrate / 2 * 3)

    companion object {
        private const val TAG = "Ta7weelMedia"
        private const val MOST_TRIES = 4
        private const val BRAND_AT = 8L

        /** Everything Media3 opens. AVI, FLV, WMV, MPEG and WMA need FFmpeg. */
        internal val videos =
            setOf(FileFormat.Mp4, FileFormat.Mov, FileFormat.Mkv, FileFormat.WebM, FileFormat.ThreeGp)
        internal val sounds = setOf(
            FileFormat.Mp3,
            FileFormat.M4a,
            FileFormat.Aac,
            FileFormat.Opus,
            FileFormat.Ogg,
            FileFormat.Flac,
            FileFormat.Wav,
            FileFormat.Amr
        ).onEach { check(it.kind == MediaKind.Audio) }

        /** Another way can work only if the file itself is fine and there is room. */
        private val ExportException.isAboutThePhone: Boolean
            get() = causes().none { it is IOException } && !isStorageFull()

        /** Not a decoder that is asked for other colours than it can give: another way does not ask it. */
        private val ExportException.isAboutTheDecoder: Boolean
            get() = errorCode == ExportException.ERROR_CODE_DECODER_INIT_FAILED ||
                errorCode == ExportException.ERROR_CODE_DECODING_FAILED

        private fun codeOf(e: ExportException): ErrorCode = when {
            e.isStorageFull() -> ErrorCode.NotEnoughSpace

            e.errorCode == ExportException.ERROR_CODE_DECODER_INIT_FAILED ||
                e.errorCode == ExportException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED -> ErrorCode.UnsupportedFormat

            else -> e.causes().firstNotNullOfOrNull { it as? IOException }?.let(::codeOf)
                ?: if (e.errorCode == ExportException.ERROR_CODE_DECODING_FAILED) {
                    ErrorCode.DamagedFile
                } else {
                    ErrorCode.Unknown
                }
        }

        private fun codeOf(e: IOException): ErrorCode = when {
            e is FileProblem -> e.code
            e.isStorageFull() -> ErrorCode.NotEnoughSpace
            e.causes().any { it is FileNotFoundException } -> ErrorCode.InputUnreadable
            e.causes().any { it is ParserException || it is EOFException } -> ErrorCode.DamagedFile
            else -> ErrorCode.Unknown
        }

        private fun Throwable.causes(): Sequence<Throwable> = generateSequence(this) { it.cause }

        /** The words of errors can hold the address of the file. The places in the code cannot. */
        private fun Throwable.withoutNames(): Throwable = Exception(
            causes().joinToString(" < ") { cause ->
                "${cause.javaClass.name}${cause.stackTrace.firstOrNull()?.let { " at $it" } ?: ""}"
            }
        ).also { it.stackTrace = emptyArray() }
    }
}
