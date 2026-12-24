package com.ta7weel.engine.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.PorterDuff
import android.net.Uri
import android.util.Log
import android.util.Size
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.files.isStorageFull
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.engine.api.Capability
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.ConvertRequest
import com.ta7weel.engine.api.Converter
import com.ta7weel.engine.api.EngineEvent
import com.ta7weel.engine.api.EngineId
import com.ta7weel.engine.api.InputRef
import com.ta7weel.engine.api.MediaInfo
import com.ta7weel.engine.api.PictureOpener
import com.ta7weel.engine.api.Turn
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

/** Converts pictures with the codecs that are part of Android. Of a moving picture it takes the first one. */
class ImageConverter internal constructor(
    private val reader: PictureReader,
    private val writers: Map<FileFormat, PictureWriter>,
    private val memory: PictureMemory,
    private val check: PhoneCheck,
    /** For the kinds of pictures that Android does not read itself. */
    private val openers: List<PictureOpener> = emptyList()
) : Converter {
    override val id = EngineId.Image

    override suspend fun capabilities(): Set<Capability> = withContext(Dispatchers.Default) {
        val sources = check.readable() + openers.filter { it.isPossible() }.map { it.format }
        check.writable(writers).map { Capability(id, it, sources) }.toSet()
    }

    override suspend fun probe(input: InputRef): MediaInfo? = withContext(Dispatchers.IO) {
        if (openers.any { it.format == input.format }) return@withContext null
        try {
            reader.header(input.uri).run { MediaInfo(size.width, size.height, moving) }
        } catch (_: IOException) {
            null
        }
    }

    override fun convert(request: ConvertRequest): Flow<EngineEvent> = flow {
        val end = try {
            converted(request)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            val code = when {
                e is FileProblem -> e.code
                e.isStorageFull() -> ErrorCode.NotEnoughSpace
                else -> ErrorCode.Unknown
            }
            EngineEvent.Failed(code, e.describe())
        } catch (e: OutOfMemoryError) {
            EngineEvent.Failed(ErrorCode.TooLarge, e.describe())
        } catch (e: RuntimeException) {
            EngineEvent.Failed(ErrorCode.Unknown, e.describe())
        }
        if (end is EngineEvent.Failed && end.code == ErrorCode.Unknown) {
            Log.w("Ta7weelImages", "${request.input.format} to ${request.target}: ${end.message}")
        }
        emit(end)
    }.flowOn(Dispatchers.Default)

    private suspend fun converted(request: ConvertRequest): EngineEvent.Output {
        val opener = openers.find { it.format == request.input.format } ?: return Conversion(request).run()
        val opened = File(request.output.parentFile, "${request.output.name}.opened")
        try {
            opener.open(request.input.uri, request.options.longestSide, opened)
            return Conversion(request, Uri.fromFile(opened)).run()
        } finally {
            opened.delete()
        }
    }

    /** The words of Android's own errors can hold the address of the file. */
    private fun Throwable.describe(): String =
        generateSequence(this) { it.cause }.take(DEEPEST_CAUSE).joinToString(" < ") {
            if (it is FileProblem) it.message.orEmpty() else it.javaClass.name
        }

    private inner class Conversion(private val request: ConvertRequest, private val source: Uri = request.input.uri) {
        private val options: ConversionOptions = request.options
        private val writer = writers[request.target]
            ?: throw FileProblem(ErrorCode.UnsupportedFormat, "${request.target} cannot be written")

        /** Holds each try, and becomes the output when it is good. */
        private val attempt = File(request.output.parentFile, "${request.output.name}.try")

        suspend fun run(): EngineEvent.Output {
            val original = reader.header(source).size
            val size = original.fitInto(options.longestSide)
            if (maxOf(size.width, size.height) > writer.longestSide) {
                throw FileProblem(ErrorCode.TooLarge, "${size.width} x ${size.height} is too much for the format")
            }
            val details = PictureDetails.read(reader, source, options)
            val needed = PictureMemory.needed(
                original = original,
                target = size,
                turnedByCamera = reader.isTurned(source),
                turned = options.turn != Turn.None,
                mayShrink = options.maxBytes != null,
                writerBytesPerPixel = writer.bytesPerPixel
            )
            val result = memory.hold(needed) { write(size, details) }
            reader.requireWhole(request.output, request.target, result)
            return EngineEvent.Output(result.width, result.height)
        }

        /** Returns the size of the finished picture. */
        private suspend fun write(size: Size, details: PictureDetails): Size {
            val limit = options.maxBytes
            if (limit == null) {
                return load(size).use { picture ->
                    save(picture, writer.percentFor(options.quality), details)
                    keep()
                    picture.size
                }
            }
            val search = SizeSearch(limit)
            load(size).use { picture ->
                if (search.findQuality(writer.qualities, { save(picture, it, details) }, ::keep)) return picture.size
            }
            // Even the lowest quality is too large, so the picture has to get smaller as well.
            var smaller = size
            while (true) {
                smaller = search.shrink(smaller)
                load(smaller).use { picture ->
                    if (search.fits(save(picture, SizeSearch.SHRUNK_QUALITY, details))) {
                        keep()
                        return picture.size
                    }
                }
            }
        }

        private suspend fun save(picture: Bitmap, quality: Int, details: PictureDetails): Long {
            val context = currentCoroutineContext()
            attempt.delete()
            writer.write(picture, quality, details, attempt) { context.ensureActive() }
            return attempt.length()
        }

        private fun keep() {
            if (!attempt.renameTo(request.output)) throw IOException("The result could not be kept")
        }

        private suspend fun load(size: Size): Bitmap {
            currentCoroutineContext().ensureActive()
            val picture = reader.read(source, size, keepColors = writer.keepsColors, mutable = !writer.keepsAlpha)
            if (!writer.keepsAlpha && picture.hasAlpha()) {
                // White paper behind it, where most formats without transparency would show black.
                Canvas(picture).drawColor(Color.WHITE, PorterDuff.Mode.DST_OVER)
                picture.setHasAlpha(false)
            }
            if (options.turn == Turn.None) return picture
            return picture.use {
                val matrix = Matrix().apply { postRotate(options.turn.degrees.toFloat()) }
                Bitmap.createBitmap(it, 0, 0, it.width, it.height, matrix, false)
            }
        }
    }

    companion object {
        private const val DEEPEST_CAUSE = 5

        /** [openers] add kinds of pictures that another engine reads. */
        fun create(context: Context, openers: List<PictureOpener> = emptyList()): ImageConverter {
            val reader = PictureReader(context.contentResolver)
            return ImageConverter(
                reader = reader,
                writers = pictureWriters(),
                memory = PictureMemory(PictureMemory.limitOf(context)),
                check = PhoneCheck(reader, context.cacheDir),
                openers = openers + SvgOpener(context.contentResolver)
            )
        }
    }
}

internal val Bitmap.size: Size get() = Size(width, height)

/** Frees the memory at once. Waiting for the garbage collector would let the next picture come too early. */
internal inline fun <T> Bitmap.use(block: (Bitmap) -> T): T = try {
    block(this)
} finally {
    recycle()
}
