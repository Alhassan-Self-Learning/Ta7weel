package com.ta7weel.engine.ffmpeg

import android.content.Context
import android.net.Uri
import android.os.Build
import android.util.Log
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
import com.ta7weel.engine.api.PictureOpener
import com.ta7weel.engine.api.Route
import com.ta7weel.engine.api.VideoCodec
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import kotlin.math.abs
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Converts what Android itself cannot: to MP3 and other sounds, to pictures that move, and from old kinds of video.
 *
 * Only one conversion runs at a time. If a file ends the process of FFmpeg, no other job is lost with it.
 */
class FfmpegConverter(private val context: Context) : Converter {
    private val process = EngineProcess(context)
    private val turn = Mutex()

    override val id = EngineId.Ffmpeg

    override fun joins(target: FileFormat) = target == FileFormat.Gif || target == FileFormat.WebP

    /** Reads TIFF, for the engine that writes pictures. */
    val tiff: PictureOpener = object : PictureOpener {
        override val format = FileFormat.Tiff

        override suspend fun isPossible() = canRun()

        override suspend fun open(uri: Uri, longestSide: Int?, result: File) = turn.withLock {
            if (TiffHeader.isJpegInside(context.contentResolver, uri)) {
                throw FileProblem(ErrorCode.UnsupportedFormat, "FFmpeg would show this kind of TIFF as black")
            }
            val answer = process.run(Recipes.tiff(CommandFile.Source(uri), result))
            if (!answer.isGood) throw answer.problem()
        }
    }

    override suspend fun capabilities(): Set<Capability> {
        if (!canRun()) return emptySet()
        val moving = videos + PictureFrames.readable()
        return listOf(
            FileFormat.Mp3 to videos + sounds,
            FileFormat.Opus to videos + sounds,
            FileFormat.Ogg to videos + sounds,
            FileFormat.Flac to videos + sounds,
            FileFormat.M4a to videos + sounds,
            FileFormat.Wav to videos + sounds,
            FileFormat.Mp4 to videos + FileFormat.Gif,
            FileFormat.Gif to moving,
            FileFormat.WebP to moving
        ).map { (target, sources) ->
            val codecs = if (target == FileFormat.Mp4) setOf(VideoCodec.H264) else emptySet()
            Capability(id, target, sources, Route.OwnCodec, codecs, Recipes.kept(target))
        }.toSet()
    }

    /** The library is made for processors with 64 bits. This also finds out whether it starts at all. */
    private suspend fun canRun(): Boolean {
        if (Build.SUPPORTED_64_BIT_ABIS.none { it in processors }) return false
        return try {
            process.run(Command.Builder(Tool.FFmpeg).add("-version").build()).isGood
        } catch (e: IOException) {
            Log.w(TAG, "FFmpeg does not run here: ${e.message}")
            false
        }
    }

    override suspend fun probe(input: InputRef): MediaInfo? = looking(input) { facts ->
        MediaInfo(
            width = facts.picture?.width ?: 0,
            height = facts.picture?.height ?: 0,
            durationMs = facts.durationMs,
            canTrim = facts.durationMs != null,
            hasSound = facts.sound != null,
            hdr = facts.picture?.hdr == true
        )
    }

    override suspend fun estimate(input: InputRef, target: FileFormat, options: ConversionOptions): Estimate? =
        looking(input) { Recipes(CommandFile.Source(input.uri), it, target, options).estimate() }

    /** Pictures are left to the engine that reads them. Null when the file is damaged or cannot become the target. */
    private suspend fun <T> looking(input: InputRef, use: (Facts) -> T?): T? {
        if (input.format.kind == MediaKind.Image) return null
        repeat(2) {
            try {
                return use(look(CommandFile.Source(input.uri)))
            } catch (e: EngineDied) {
                // Perhaps another file did that, or a cancelled job.
                Log.w(TAG, "Could not look into a file: ${e.message}")
            } catch (_: IOException) {
                return null
            }
        }
        return null
    }

    private suspend fun look(file: CommandFile): Facts {
        val answer = process.run(Facts.command(file))
        return if (answer.isGood) Facts.read(answer.text) else throw answer.problem()
    }

    override fun convert(request: ConvertRequest): Flow<EngineEvent> = channelFlow {
        val end = try {
            turn.withLock {
                val conversion = Conversion(request, this)
                try {
                    conversion.run()
                } finally {
                    conversion.cleanUp()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: EngineDied) {
            Log.w(TAG, e.message.orEmpty())
            EngineEvent.Failed(ErrorCode.Unknown, e.message.orEmpty())
        } catch (e: IOException) {
            val code = when {
                e is FileProblem -> e.code
                e.isStorageFull() -> ErrorCode.NotEnoughSpace
                else -> ErrorCode.Unknown
            }
            // The words of other errors can hold the name of the file.
            EngineEvent.Failed(code, if (e is FileProblem) e.message.orEmpty() else e.javaClass.name)
        } catch (e: OutOfMemoryError) {
            EngineEvent.Failed(ErrorCode.TooLarge, e.javaClass.name)
        } catch (e: RuntimeException) {
            EngineEvent.Failed(ErrorCode.Unknown, e.javaClass.name)
        }
        send(end)
    }.flowOn(Dispatchers.Default)

    private inner class Conversion(
        private val request: ConvertRequest,
        private val events: ProducerScope<EngineEvent>
    ) {
        private val options = request.options
        private val output = request.output
        private val source = CommandFile.Source(request.input.uri)
        private val helpers = mutableListOf<File>()

        fun cleanUp() = helpers.forEach { it.delete() }

        suspend fun run(): EngineEvent.Output {
            if (request.others.isNotEmpty()) return joinPictures()
            if (request.input.format.kind == MediaKind.Image && request.input.format != FileFormat.Gif) {
                throw FileProblem(ErrorCode.UnsupportedFormat, "One picture alone does not move")
            }
            val facts = look(source)
            val recipes = Recipes(source, facts, request.target, options)
            return when (request.target) {
                FileFormat.Mp4 -> toVideo(facts, recipes)
                FileFormat.Gif -> toGif(recipes)
                FileFormat.WebP -> toWebP(recipes)
                else -> toSound(facts, recipes)
            }
        }

        private suspend fun toSound(facts: Facts, recipes: Recipes): EngineEvent.Output {
            run(recipes.sound(tagsFor(recipes), output), recipes.durationMs)
            val result = verified(facts, recipes)
            if (result.sound == null) throw FileProblem(ErrorCode.DamagedFile, "The result has no sound")
            return EngineEvent.Output(durationMs = result.durationMs)
        }

        private suspend fun toVideo(facts: Facts, recipes: Recipes): EngineEvent.Output {
            val tags = tagsFor(recipes)
            if (recipes.copiesPicture) {
                run(recipes.copy(tags, output), recipes.durationMs)
            } else {
                encode(recipes, tags)
            }
            val result = verified(facts, recipes)
            if (result.picture == null) throw FileProblem(ErrorCode.DamagedFile, "The result has no picture")
            val note = when {
                facts.picture?.hdr == true && options.keepHdr -> ResultNote.StandardColors

                (options.videoCodec ?: VideoCodec.H264) != VideoCodec.H264 && !recipes.copiesPicture ->
                    ResultNote.SavedAsH264

                else -> null
            }
            return EngineEvent.Output(result.picture.width, result.picture.height, result.durationMs, note)
        }

        /** Tries until the file is small enough, and with Android's own encoder if the one of the phone fails. */
        private suspend fun encode(recipes: Recipes, tags: File?) {
            var plan = recipes.planVideo()
            var encoder: String? = null
            var tries = 0
            while (true) {
                try {
                    run(recipes.video(plan, encoder, tags, output), recipes.durationMs)
                    // Some encoders give up and say nothing.
                    if (look(CommandFile.Own(output)).picture == null) {
                        throw FileProblem(ErrorCode.DamagedFile, "The encoder made no picture")
                    }
                } catch (e: FileProblem) {
                    if (encoder != null || e.code == ErrorCode.NotEnoughSpace) throw e
                    Log.w(TAG, "The encoder of the phone failed: ${e.message}")
                    encoder = OWN_ENCODER
                    continue
                }
                val limit = options.maxBytes ?: return
                val size = output.length()
                if (size <= limit) return
                if (++tries == MOST_TRIES) throw FileProblem(ErrorCode.TooLarge, "No try was small enough")
                Log.i(TAG, "$size bytes are more than $limit")
                plan = recipes.planVideo(limit * limit / size)
            }
        }

        private suspend fun toGif(recipes: Recipes): EngineEvent.Output {
            val palette = beside("palette")
            run(recipes.palette(palette), null)
            report(HALF)
            run(recipes.gif(palette, output), recipes.durationMs, from = HALF)
            return moved(look(CommandFile.Own(output)), recipes.durationMs)
        }

        private suspend fun toWebP(recipes: Recipes): EngineEvent.Output {
            val steps = beside("steps")
            coroutineScope {
                val watching = launch { watch(steps, recipes.durationMs) }
                run(recipes.webP(steps, output), null)
                watching.cancel()
            }
            return moved(look(CommandFile.Own(output)), recipes.durationMs)
        }

        private suspend fun joinPictures(): EngineEvent.Output {
            val frames = beside("frames")
            PictureFrames(context, options).write(request.inputs.map { it.uri }, frames) {
                report(it * HALF / request.inputs.size)
            }
            val lengthMs = request.inputs.size.toLong() * options.pictureMs
            if (request.target == FileFormat.Gif) {
                val palette = beside("palette")
                run(Recipes.paletteOf(frames, palette), null)
                run(Recipes.gifOf(frames, palette, options, output), lengthMs, from = HALF)
            } else {
                run(Recipes.webPOf(frames, options, output), lengthMs, from = HALF)
            }
            return moved(look(CommandFile.Own(output)), lengthMs)
        }

        private fun moved(result: Facts, lengthMs: Long?): EngineEvent.Output {
            val picture = result.picture ?: throw FileProblem(ErrorCode.DamagedFile, "The result has no picture")
            // A WebP does not say how long it is.
            return EngineEvent.Output(picture.width, picture.height, result.durationMs ?: lengthMs)
        }

        private suspend fun verified(facts: Facts, recipes: Recipes): Facts {
            val result = look(CommandFile.Own(output))
            val length = result.durationMs ?: throw FileProblem(ErrorCode.DamagedFile, "The result has no length")
            val expected = recipes.durationMs ?: return result
            val isWhole = if (facts.guessedLength) {
                length >= expected / 2
            } else {
                abs(length - expected) <= maxOf(expected / 20, 1000)
            }
            if (!isWhole) throw FileProblem(ErrorCode.DamagedFile, "$length milliseconds long instead of $expected")
            return result
        }

        private suspend fun run(command: Command, lengthMs: Long?, from: Int = 0) {
            val answer = process.run(command) { doneMs ->
                if (lengthMs != null && lengthMs > 0 && doneMs > 0) {
                    report(from + ((100 - from) * doneMs / lengthMs).toInt().coerceAtMost(99 - from))
                }
            }
            if (!answer.isGood) throw answer.problem()
        }

        /** Reads the last line of the file again and again. */
        private suspend fun watch(steps: File, lengthMs: Long?) {
            if (lengthMs == null || lengthMs <= 0) return
            while (true) {
                delay(LOOK_PAUSE_MS)
                val seconds = lastTime(steps) ?: continue
                report((100_000 * seconds / lengthMs).toInt().coerceIn(0, 99))
            }
        }

        private fun lastTime(steps: File): Double? = try {
            RandomAccessFile(steps, "r").use { file ->
                val end = ByteArray(min(file.length(), LONGEST_TIME).toInt())
                file.seek(file.length() - end.size)
                file.readFully(end)
                // What comes after the last end of a line is still being written.
                String(end, Charsets.US_ASCII).substringBeforeLast('\n', "").substringAfterLast('\n').toDoubleOrNull()
            }
        } catch (_: IOException) {
            // FFmpeg has not begun yet.
            null
        }

        private fun report(percent: Int) {
            events.trySend(EngineEvent.Progress(percent))
        }

        private fun tagsFor(recipes: Recipes): File? = recipes.tags.takeIf { it.isNotEmpty() }?.let { tags ->
            beside("tags").apply { writeText(Recipes.tagFile(tags)) }
        }

        /** A file that is only needed on the way. */
        private fun beside(name: String) = File(output.parentFile, "${output.name}.$name").also { helpers += it }
    }

    companion object {
        private const val TAG = "Ta7weelFfmpeg"
        private const val MOST_TRIES = 4
        private const val HALF = 50
        private const val LOOK_PAUSE_MS = 500L

        /** More bytes than two lines have. */
        private const val LONGEST_TIME = 64L

        /** Part of Android since version 10, on every phone. */
        private const val OWN_ENCODER = "c2.android.avc.encoder"
        private val processors = setOf("arm64-v8a", "x86_64")

        private val videos = FileFormat.entries.filter { it.kind == MediaKind.Video }.toSet()
        private val sounds = FileFormat.entries.filter { it.kind == MediaKind.Audio }.toSet()

        /** FFmpeg has one number for most errors, and says the rest in words. None of them hold a name. */
        private fun Answer.problem(): FileProblem {
            val problem = when {
                "No space left on device" in text -> ErrorCode.NotEnoughSpace
                unknownFormat.any { it in text } -> ErrorCode.UnsupportedFormat
                "Invalid data found" in text -> ErrorCode.DamagedFile
                "Cannot allocate memory" in text -> ErrorCode.TooLarge
                else -> ErrorCode.Unknown
            }
            val last = text.lines().filter { it.isNotBlank() }.takeLast(3).joinToString(" | ")
            return FileProblem(problem, "FFmpeg ended with $code: $last")
        }

        private val unknownFormat =
            listOf("Decoder not found", "no decoder found", "Unknown decoder", "Not yet implemented")
    }
}
