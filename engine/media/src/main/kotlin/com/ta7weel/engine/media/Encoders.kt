package com.ta7weel.engine.media

import android.content.Context
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.AudioEncoderSettings
import androidx.media3.transformer.Codec
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EncoderSelector
import androidx.media3.transformer.EncoderUtil
import androidx.media3.transformer.VideoEncoderSettings
import com.google.common.collect.ImmutableList
import com.ta7weel.core.model.ResultNote
import com.ta7weel.engine.api.VideoCodec

/** One way to carry out a plan. When a phone fails at the first one, the next one is tried. */
internal data class Way(
    val colors: Colors = Colors.Same,
    /** The encoder that is part of Android instead of the one of the phone's maker. */
    val withoutHardware: Boolean = false,
    /** What the user has to know when this one worked. */
    val note: ResultNote? = null
)

/** The encoders of this phone. */
@OptIn(UnstableApi::class)
internal interface Encoders {
    fun videoCodecs(): Set<VideoCodec>

    fun canWriteSound(): Boolean

    fun factoryFor(plan: MediaPlan, way: Way): Codec.EncoderFactory
}

@OptIn(UnstableApi::class)
internal class PhoneEncoders(private val context: Context) : Encoders {
    /**
     * H.264 is there on every phone. The others are offered only with an encoder in hardware, because Android's own
     * ones take many times as long as the video.
     */
    override fun videoCodecs(): Set<VideoCodec> = VideoCodec.entries.filter { codec ->
        encodersFor(codec.mimeType).any { codec == VideoCodec.H264 || it.isHardwareAccelerated }
    }.toSet()

    override fun canWriteSound() = encodersFor(MimeTypes.AUDIO_AAC).isNotEmpty()

    private fun encodersFor(mimeType: String): List<MediaCodecInfo> =
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { info ->
            info.isEncoder && info.supportedTypes.any { it.equals(mimeType, ignoreCase = true) }
        }

    /** Media3 encodes a track as soon as settings for it are given, so a copy must have none. */
    override fun factoryFor(plan: MediaPlan, way: Way): Codec.EncoderFactory = DefaultEncoderFactory.Builder(context)
        .setEnableFallback(true)
        .apply {
            (plan.picture as? PicturePlan.Encode)?.let {
                setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(it.bitrate).build())
            }
            (plan.sound as? SoundPlan.Encode)?.let {
                setRequestedAudioEncoderSettings(AudioEncoderSettings.Builder().setBitrate(it.bitrate).build())
            }
            if (way.withoutHardware) setVideoEncoderSelector(androidsOwn)
        }
        .build()

    private companion object {
        val androidsOwn = EncoderSelector { mimeType ->
            ImmutableList.copyOf(EncoderUtil.getSupportedEncoders(mimeType).filter { !it.isHardwareAccelerated })
        }
    }
}
