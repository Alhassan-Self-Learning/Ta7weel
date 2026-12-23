package com.ta7weel.engine.media

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.inspector.MediaExtractorCompat
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.engine.media.MediaReader.Companion.US_PER_SECOND
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Writes the sound of a file as WAV: every sample as the decoder gives it. Media3 has no way around its encoders,
 * and there is nothing to encode here.
 */
@OptIn(UnstableApi::class)
internal class SampleWriter(private val context: Context) {
    suspend fun write(source: Uri, plan: MediaPlan, output: File, onPercent: suspend (Int) -> Unit) {
        val extractor = MediaExtractorCompat(context)
        extractor.use {
            extractor.setDataSource(context, source, null)
            val formats = extractor.formats()
            val track = formats.indexOfFirst { it.mimeType.startsWith("audio/") }
            if (track < 0) throw FileProblem(ErrorCode.NoSound, "There is no sound in the file")
            extractor.selectTrack(track)
            if (plan.startUs > 0) extractor.seekTo(plan.startUs, MediaExtractorCompat.SEEK_TO_PREVIOUS_SYNC)
            WavFile(output, plan.startUs, plan.endUs ?: Long.MAX_VALUE).use { wav ->
                val progress = Progress(plan, onPercent)
                val format = formats[track]
                if (format.mimeType == MimeTypes.AUDIO_RAW) {
                    copy(extractor, format, wav, progress)
                } else {
                    decode(extractor, format, wav, progress)
                }
                if (wav.isEmpty) throw FileProblem(ErrorCode.DamagedFile, "No sound could be read")
            }
        }
    }

    private suspend fun copy(extractor: MediaExtractorCompat, format: MediaFormat, wav: WavFile, progress: Progress) {
        wav.start(format)
        var buffer = ByteBuffer.allocateDirect(COPY_BYTES)
        while (true) {
            progress.at(extractor.sampleTime)
            val size = extractor.sampleSize
            if (size < 0 || extractor.sampleTime >= wav.endUs) return
            if (size > buffer.capacity()) buffer = ByteBuffer.allocateDirect(size.toInt())
            buffer.clear()
            extractor.readSampleData(buffer, 0)
            wav.add(buffer, extractor.sampleTime)
            if (!extractor.moveOn()) return
        }
    }

    private suspend fun decode(extractor: MediaExtractorCompat, format: MediaFormat, wav: WavFile, progress: Progress) {
        val name = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .firstOrNull { it.canDecode(format.mimeType) }?.name
            ?: throw FileProblem(ErrorCode.UnsupportedFormat, "No decoder for ${format.mimeType}")
        val codec = MediaCodec.createByCodecName(name)
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            pump(extractor, codec, wav, progress)
        } catch (e: MediaCodec.CodecException) {
            throw FileProblem(ErrorCode.DamagedFile, "The decoder gave up: ${e.diagnosticInfo}", e)
        } finally {
            codec.release()
        }
    }

    private fun MediaCodecInfo.canDecode(mimeType: String) =
        !isEncoder && supportedTypes.any { it.equals(mimeType, ignoreCase = true) }

    private suspend fun pump(extractor: MediaExtractorCompat, codec: MediaCodec, wav: WavFile, progress: Progress) {
        val info = MediaCodec.BufferInfo()
        var more = extractor.sampleTime >= 0
        var toldTheEnd = false
        while (true) {
            progress.at(info.presentationTimeUs)
            if (!toldTheEnd) {
                val index = codec.dequeueInputBuffer(WAIT_US)
                if (index >= 0 && more && extractor.sampleTime < wav.endUs) {
                    more = feed(extractor, codec, index)
                } else if (index >= 0) {
                    codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    toldTheEnd = true
                }
            }
            val index = codec.dequeueOutputBuffer(info, WAIT_US)
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) wav.start(codec.outputFormat)
            if (index < 0) continue
            if (info.size > 0) {
                val buffer = checkNotNull(codec.getOutputBuffer(index))
                buffer.position(info.offset).limit(info.offset + info.size)
                wav.add(buffer, info.presentationTimeUs)
            }
            codec.releaseOutputBuffer(index, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
        }
    }

    /** Returns false when there is nothing more to read. */
    private fun feed(extractor: MediaExtractorCompat, codec: MediaCodec, index: Int): Boolean {
        val time = extractor.sampleTime
        val size = extractor.readSampleData(checkNotNull(codec.getInputBuffer(index)), 0)
        codec.queueInputBuffer(index, 0, size.coerceAtLeast(0), time, 0)
        return extractor.moveOn()
    }

    private class Progress(private val plan: MediaPlan, private val onPercent: suspend (Int) -> Unit) {
        private var last = 0

        suspend fun at(timeUs: Long) {
            currentCoroutineContext().ensureActive()
            val length = plan.durationUs ?: return
            val percent = ((timeUs - plan.startUs) * 100 / length).toInt().coerceIn(0, 100)
            if (percent > last) {
                last = percent
                onPercent(percent)
            }
        }
    }

    private companion object {
        const val COPY_BYTES = 64 * 1024
        const val WAIT_US = 5_000L
    }
}

/** Keeps only the samples between [startUs] and [endUs], to the exact one. */
@OptIn(UnstableApi::class)
internal class WavFile(private val file: File, private val startUs: Long, val endUs: Long) : Closeable {
    private val output = BufferedOutputStream(file.outputStream(), BUFFER_BYTES)
    private var shape: Shape? = null
    private var written = 0L

    val isEmpty get() = written == 0L

    private data class Shape(val channels: Int, val rate: Int, val bits: Int, val float: Boolean, val swap: Boolean) {
        val frameBytes = channels * bits / 8
    }

    /** Some decoders tell the format twice. It cannot change once there is sound in the file. */
    fun start(format: MediaFormat) {
        val encoding = format.int(MediaFormat.KEY_PCM_ENCODING) ?: C.ENCODING_PCM_16BIT
        val new = Shape(
            channels = checkNotNull(format.int(MediaFormat.KEY_CHANNEL_COUNT)),
            rate = checkNotNull(format.int(MediaFormat.KEY_SAMPLE_RATE)),
            bits = when (encoding) {
                C.ENCODING_PCM_8BIT -> 8
                C.ENCODING_PCM_16BIT, C.ENCODING_PCM_16BIT_BIG_ENDIAN -> 16
                C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> 24
                C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT, C.ENCODING_PCM_32BIT_BIG_ENDIAN -> 32
                else -> throw FileProblem(ErrorCode.UnsupportedFormat, "Samples of kind $encoding")
            },
            float = encoding == C.ENCODING_PCM_FLOAT,
            swap = encoding in bigEndian
        )
        val old = shape
        if (old == null) {
            output.write(header(new, 0))
            shape = new
        } else if (old != new) {
            throw FileProblem(ErrorCode.UnsupportedFormat, "The sound changes from $old to $new")
        }
    }

    fun add(samples: ByteBuffer, timeUs: Long) {
        val shape = checkNotNull(shape) { "Samples before their format" }
        val frames = samples.remaining() / shape.frameBytes
        val first = framesUntil(startUs - timeUs, shape).coerceIn(0, frames.toLong()).toInt()
        val end = framesUntil(endUs - timeUs, shape).coerceIn(first.toLong(), frames.toLong()).toInt()
        val bytes = ByteArray((end - first) * shape.frameBytes)
        samples.position(samples.position() + first * shape.frameBytes)
        samples.get(bytes)
        if (shape.swap) swap(bytes, shape.bits / 8)
        written += bytes.size
        if (written > MOST_BYTES) throw FileProblem(ErrorCode.TooLarge, "A WAV file ends at 4 GB")
        output.write(bytes)
    }

    private fun framesUntil(timeUs: Long, shape: Shape): Long =
        if (timeUs >= Long.MAX_VALUE / 2) Long.MAX_VALUE else timeUs * shape.rate / US_PER_SECOND

    private fun swap(bytes: ByteArray, width: Int) {
        for (start in bytes.indices step width) bytes.reverse(start, start + width)
    }

    /** The sizes come last, because nobody knows them before. */
    override fun close() {
        output.close()
        val shape = shape ?: return
        RandomAccessFile(file, "rw").use { it.write(header(shape, written)) }
    }

    private fun header(shape: Shape, bytes: Long): ByteArray =
        ByteBuffer.allocate(HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".encodeToByteArray()).putInt((bytes + HEADER_BYTES - 8).toInt())
            put("WAVEfmt ".encodeToByteArray()).putInt(16)
            putShort(if (shape.float) 3 else 1).putShort(shape.channels.toShort())
            putInt(shape.rate).putInt(shape.rate * shape.frameBytes)
            putShort(shape.frameBytes.toShort()).putShort(shape.bits.toShort())
            put("data".encodeToByteArray()).putInt(bytes.toInt())
        }.array()

    private companion object {
        const val HEADER_BYTES = 44
        const val BUFFER_BYTES = 256 * 1024
        const val MOST_BYTES = 0xFFFF_FFFFL - HEADER_BYTES

        val bigEndian = setOf(
            C.ENCODING_PCM_16BIT_BIG_ENDIAN,
            C.ENCODING_PCM_24BIT_BIG_ENDIAN,
            C.ENCODING_PCM_32BIT_BIG_ENDIAN
        )
    }
}
