package com.ta7weel.engine.media

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.util.Clock
import androidx.media3.common.util.ExperimentalApi
import androidx.media3.common.util.UnstableApi
import androidx.media3.container.Mp4LocationData
import androidx.media3.container.Mp4TimestampData
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultAssetLoaderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.InAppMp4Muxer
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.ta7weel.engine.api.ConversionOptions
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** The ways to give a video with HDR the standard colours. Which of them work depends on the phone. */
@OptIn(UnstableApi::class, ExperimentalApi::class)
internal enum class Colors(val mode: Int) {
    /** Nothing to do, or HDR stays. */
    Same(Composition.HDR_MODE_KEEP_HDR),
    ByGraphics(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL),
    ByDecoder(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_MEDIACODEC),

    /** Reads HDR as if it were standard, which looks grey, and then corrects that with [StandardColors]. */
    ByOwnEffect(Composition.HDR_MODE_EXPERIMENTAL_FORCE_INTERPRET_HDR_AS_SDR)
}

/** Writes MP4 and M4A with Media3. */
@OptIn(UnstableApi::class)
internal class Exporter(private val context: Context, private val encoders: Encoders) {
    /** Throws [ExportException]. [onPercent] is not called when the length is not known. */
    suspend fun export(
        source: Uri,
        contents: Contents,
        plan: MediaPlan,
        way: Way,
        options: ConversionOptions,
        output: File,
        onPercent: suspend (Int) -> Unit
    ): ExportResult {
        val thread = HandlerThread("Ta7weelMedia").apply { start() }
        try {
            return withContext(Handler(thread.looper).asCoroutineDispatcher()) {
                val done = CompletableDeferred<ExportResult>()
                val transformer = Transformer.Builder(context)
                    .setLooper(thread.looper)
                    .setEncoderFactory(encoders.factoryFor(plan, way))
                    .setAssetLoaderFactory(
                        DefaultAssetLoaderFactory(context, decodersFor(context, way), Clock.DEFAULT, null)
                    )
                    .setMuxerFactory(
                        InAppMp4Muxer.Factory { keepOnly(options, it) }
                            // Otherwise every file has 400 KB of nothing at its start.
                            .setAttemptStreamableOutputEnabled(false)
                    )
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    // A hot phone can be very slow without being stuck. Media3 would give up after ten seconds.
                    .setMaxDelayBetweenMuxerSamplesMs(MOST_SILENCE_MS)
                    .apply { videoType(contents, plan)?.let(::setVideoMimeType) }
                    .addListener(Outcome(done))
                    .build()
                transformer.start(compositionOf(source, contents, plan, way), output.path)
                try {
                    val progress = ProgressHolder()
                    while (true) {
                        withTimeoutOrNull(PROGRESS_MS) { done.await() }?.let { return@withContext it }
                        if (transformer.getProgress(progress) == Transformer.PROGRESS_STATE_AVAILABLE) {
                            onPercent(progress.progress)
                        }
                    }
                    @Suppress("UNREACHABLE_CODE")
                    error("The loop only ends with a result")
                } finally {
                    if (!done.isCompleted) transformer.cancel()
                }
            }
        } finally {
            thread.quitSafely()
        }
    }

    private class Outcome(private val done: CompletableDeferred<ExportResult>) : Transformer.Listener {
        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
            done.complete(exportResult)
        }

        override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
            done.completeExceptionally(exportException)
        }
    }

    private fun videoType(contents: Contents, plan: MediaPlan): String? = when (val picture = plan.picture) {
        null -> null
        PicturePlan.Copy -> contents.picture?.mimeType
        is PicturePlan.Encode -> picture.codec.mimeType
    }

    private fun compositionOf(source: Uri, contents: Contents, plan: MediaPlan, way: Way): Composition {
        val clip = MediaItem.ClippingConfiguration.Builder()
            .setStartPositionUs(plan.startUs)
            .apply { plan.endUs?.let(::setEndPositionUs) }
            .setStartsAtKeyFrame(plan.picture == PicturePlan.Copy)
            .build()
        val item = EditedMediaItem.Builder(
            MediaItem.Builder().setUri(source).setClippingConfiguration(clip).build()
        )
            .setRemoveVideo(plan.picture == null)
            .setRemoveAudio(plan.sound == null)
            .setEffects(Effects(soundEffects(plan), pictureEffects(contents, plan, way)))
            .build()
        val tracks = setOfNotNull(
            C.TRACK_TYPE_VIDEO.takeIf { plan.picture != null },
            C.TRACK_TYPE_AUDIO.takeIf { plan.sound != null }
        )
        val sequence = EditedMediaItemSequence.Builder(tracks).addItems(listOf(item)).build()
        return Composition.Builder(sequence).setHdrMode(way.colors.mode).build()
    }

    private fun pictureEffects(contents: Contents, plan: MediaPlan, way: Way): List<Effect> {
        val picture = plan.picture as? PicturePlan.Encode ?: return emptyList()
        val original = checkNotNull(contents.picture)
        return buildList {
            if (way.colors == Colors.ByOwnEffect) add(StandardColors(checkNotNull(original.curve)))
            if (picture.width != original.width || picture.height != original.height) {
                add(
                    Presentation.createForWidthAndHeight(
                        picture.width,
                        picture.height,
                        Presentation.LAYOUT_STRETCH_TO_FIT
                    )
                )
            }
        }
    }

    /** Few phones can write more than two channels, and nobody hears more on one. */
    private fun soundEffects(plan: MediaPlan): List<AudioProcessor> {
        if (plan.sound !is SoundPlan.Encode) return emptyList()
        val mixer = ChannelMixingAudioProcessor()
        mixer.putChannelMixingMatrix(ChannelMixingMatrix.createForConstantPower(1, 1))
        for (channels in 2..6) {
            mixer.putChannelMixingMatrix(ChannelMixingMatrix.createForConstantPower(channels, 2))
        }
        mixer.putChannelMixingMatrix(ChannelMixingMatrix(8, 2, eightChannels))
        return listOf(mixer, SilentEnd())
    }

    /** What is not listed here never reaches the new file. */
    private fun keepOnly(options: ConversionOptions, entries: MutableSet<Metadata.Entry>) {
        entries.retainAll { entry ->
            when (entry) {
                is Mp4LocationData -> options.keepLocation
                is Mp4TimestampData -> options.keepDetails
                else -> false
            }
        }
    }

    private companion object {
        const val PROGRESS_MS = 500L
        const val MOST_SILENCE_MS = 60_000L

        /** Front left and right, centre, low, back left and right, side left and right. To left and right. */
        val eightChannels = floatArrayOf(
            0.5f, 0f,
            0f, 0.5f,
            0.35f, 0.35f,
            0.25f, 0.25f,
            0.35f, 0f,
            0f, 0.35f,
            0.35f, 0f,
            0f, 0.35f
        )
    }
}
