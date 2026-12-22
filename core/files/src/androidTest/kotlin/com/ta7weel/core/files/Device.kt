package com.ta7weel.core.files

import android.content.ContentUris
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

internal val context: Context get() = ApplicationProvider.getApplicationContext()

/** Runs a command the way `adb shell` does. The shell counts as another app. */
internal fun shell(command: String): String {
    val output = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
    return ParcelFileDescriptor.AutoCloseInputStream(output).use { it.readBytes().decodeToString() }
}

/** What an app sees that has no special rights: no pending files. */
internal fun visibleFiles(folder: String): Map<String, Uri> = buildMap {
    val files = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    val columns = arrayOf(MediaColumns._ID, MediaColumns.DISPLAY_NAME)
    context.contentResolver.query(files, columns, "${MediaColumns.RELATIVE_PATH} = ?", arrayOf(folder), null)?.use {
        while (it.moveToNext()) put(it.getString(1), ContentUris.withAppendedId(files, it.getLong(0)))
    }
}

/** What is really on the storage, hidden files included. */
internal fun filesOnDisk(folder: String): List<String> =
    shell("ls -A /storage/emulated/0/$folder").lines().filter { it.isNotBlank() }

internal fun deleteEverything(folder: String) {
    visibleFiles(folder).values.forEach { context.contentResolver.delete(it, null, null) }
}

internal fun finishedFile(content: ByteArray): File =
    File.createTempFile("finished", null, context.cacheDir).apply { writeBytes(content) }

/** A second of silence as a real M4A file, made with the phone's own encoder. */
internal fun recordSilence(): ByteArray {
    val file = File.createTempFile("silence", null, context.cacheDir)
    val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, 1).apply {
        setInteger(MediaFormat.KEY_BIT_RATE, 64_000)
        setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
    }
    val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
    val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
    encoder.start()
    val info = MediaCodec.BufferInfo()
    var samples = 0
    var track = -1
    var inputDone = false
    while (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM == 0) {
        val input = if (inputDone) -1 else encoder.dequeueInputBuffer(10_000)
        if (input >= 0) {
            val size = checkNotNull(encoder.getInputBuffer(input)).run { put(ByteArray(remaining())).position() }
            inputDone = samples >= SAMPLE_RATE
            val flags = if (inputDone) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0
            encoder.queueInputBuffer(input, 0, if (inputDone) 0 else size, samples * 1_000_000L / SAMPLE_RATE, flags)
            samples += size / 2
        }
        val output = encoder.dequeueOutputBuffer(info, 10_000)
        if (output == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
            track = muxer.addTrack(encoder.outputFormat)
            muxer.start()
        } else if (output >= 0) {
            val isSetUp = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
            if (!isSetUp && info.size > 0) {
                muxer.writeSampleData(track, checkNotNull(encoder.getOutputBuffer(output)), info)
            }
            encoder.releaseOutputBuffer(output, false)
        }
    }
    encoder.release()
    muxer.stop()
    muxer.release()
    return file.readBytes()
}

private const val SAMPLE_RATE = 44_100
