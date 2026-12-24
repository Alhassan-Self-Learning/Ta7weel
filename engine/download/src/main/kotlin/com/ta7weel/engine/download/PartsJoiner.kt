package com.ta7weel.engine.download

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.FileDataSource
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.ForwardingTimeline
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.WrappingMediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import java.io.File

/** Makes one file of the picture and the sound of a video, for sites that keep them apart. Nothing is encoded again. */
@OptIn(UnstableApi::class)
class PartsJoiner(private val context: Context) {
    /**
     * [parts] can also be a single file that a site delivers in pieces. It is then packed like any other file.
     * [onlySound] leaves out the picture, for sites that do not keep the sound alone.
     */
    suspend fun join(parts: List<File>, output: File, onlySound: Boolean = false): Downloaded.AFile {
        val item = MediaItem.fromUri(Uri.fromFile(parts.first()))
        return StreamJoiner(context).join(Together(parts), item, output, onlySound)
    }

    private class Together(private val parts: List<File>) : MediaSource.Factory {
        private val one = ProgressiveMediaSource.Factory(FileDataSource.Factory())

        override fun createMediaSource(mediaItem: MediaItem): MediaSource {
            val sources = parts.map { WithoutLength(one.createMediaSource(MediaItem.fromUri(Uri.fromFile(it)))) }
            return sources.singleOrNull() ?: MergingMediaSource(*sources.toTypedArray())
        }

        override fun getSupportedTypes(): IntArray = one.supportedTypes

        // Files on the phone have no protection and no connection that could fail.
        override fun setDrmSessionManagerProvider(provider: DrmSessionManagerProvider) = this

        override fun setLoadErrorHandlingPolicy(policy: LoadErrorHandlingPolicy) = this
    }

    /**
     * In a file made of pieces each one can name a length, so the whole seems to grow while it is read. Media3 takes that
     * for a fault. It needs no length, because it reads to the end.
     */
    private class WithoutLength(source: MediaSource) : WrappingMediaSource(source) {
        override fun onChildSourceInfoRefreshed(newTimeline: Timeline) = refreshSourceInfo(
            object : ForwardingTimeline(newTimeline) {
                override fun getWindow(index: Int, window: Window, projectionUs: Long): Window =
                    super.getWindow(index, window, projectionUs).apply { durationUs = C.TIME_UNSET }

                override fun getPeriod(index: Int, period: Period, setIds: Boolean): Period =
                    super.getPeriod(index, period, setIds).apply { durationUs = C.TIME_UNSET }
            }
        )
    }
}
