package com.ta7weel.engine.download

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultAssetLoaderFactory
import androidx.media3.transformer.DefaultDecoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.InAppMp4Muxer
import androidx.media3.transformer.Transformer
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.files.NotEnoughSpace
import com.ta7weel.core.files.isStorageFull
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/** Puts the parts of a stream into one MP4 file. Picture and sound are copied as they are. */
@OptIn(UnstableApi::class)
internal class StreamJoiner(private val context: Context) {
    suspend fun join(
        source: MediaSource.Factory,
        item: MediaItem,
        file: File,
        onlySound: Boolean = false
    ): Downloaded.AFile {
        // Media3 wants one thread with a queue for all its calls.
        val thread = HandlerThread("Ta7weelJoin").apply { start() }
        try {
            val edited = EditedMediaItem.Builder(item).setRemoveVideo(onlySound).build()
            val result = export(source, edited, file, thread)
            val hasPicture = !onlySound && (result.videoMimeType != null || result.width > 0)
            return Downloaded.AFile(
                file,
                if (hasPicture) FileFormat.Mp4 else FileFormat.M4a,
                result.approximateDurationMs.takeIf { it != C.TIME_UNSET }
            )
        } finally {
            thread.quitSafely()
            // Nothing may write to the folder any more when this returns.
            withContext(NonCancellable + Dispatchers.IO) { thread.join(STOP_MILLIS) }
        }
    }

    private suspend fun export(source: MediaSource.Factory, item: EditedMediaItem, file: File, thread: HandlerThread) =
        suspendCancellableCoroutine { waiting ->
            val handler = Handler(thread.looper)
            val listener = object : Transformer.Listener {
                override fun onCompleted(composition: Composition, result: ExportResult) = waiting.resume(result)

                override fun onError(composition: Composition, result: ExportResult, exception: ExportException) =
                    waiting.resumeWithException(explain(exception))
            }
            handler.post {
                val loaders = DefaultAssetLoaderFactory(
                    context,
                    DefaultDecoderFactory.Builder(context).build(),
                    Clock.DEFAULT,
                    source,
                    DataSourceBitmapLoader.Builder(context).build()
                )
                val transformer = Transformer.Builder(context)
                    .setLooper(thread.looper)
                    .setAssetLoaderFactory(loaders)
                    // Android's own writer refuses some kinds of video in an MP4 file.
                    .setMuxerFactory(InAppMp4Muxer.Factory().setAttemptStreamableOutputEnabled(false))
                    .addListener(listener)
                    .build()
                waiting.invokeOnCancellation { handler.post(transformer::cancel) }
                if (waiting.isActive) transformer.start(item, file.path)
            }
        }

    private fun explain(failure: ExportException): FileProblem = if (failure.isStorageFull()) {
        NotEnoughSpace(0, 0, failure)
    } else {
        FileProblem(ErrorCode.UnsupportedFormat, "The parts do not fit together: ${failure.errorCodeName}", failure)
    }

    private companion object {
        const val STOP_MILLIS = 2_000L
    }
}
