package com.ta7weel.engine.media

import androidx.annotation.OptIn
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer

/**
 * Adds a moment of silence at the end. The AAC encoder of Android 14 forgets the last two packets it was given, which
 * is a quarter of a second in a voice recording. This way it forgets the silence.
 */
@OptIn(UnstableApi::class)
internal class SilentEnd : BaseAudioProcessor() {
    private var missing = false
    private var announced = false

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat) = inputAudioFormat

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (inputBuffer.hasRemaining()) replaceOutputBuffer(inputBuffer.remaining()).put(inputBuffer).flip()
    }

    /** Media3 announces the end again and again until everything has come out. */
    override fun onQueueEndOfStream() {
        if (!announced) missing = true
        announced = true
    }

    /** What came before can still be on its way when the end is announced, so the silence waits until it is asked for. */
    override fun getOutput(): ByteBuffer {
        if (missing && super.isEnded()) {
            missing = false
            replaceOutputBuffer(FRAMES * inputAudioFormat.bytesPerFrame).apply {
                while (hasRemaining()) put(0)
                flip()
            }
        }
        return super.getOutput()
    }

    override fun isEnded() = super.isEnded() && !missing

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        missing = false
        announced = false
    }

    override fun onReset() = onFlush(AudioProcessor.StreamMetadata.DEFAULT)

    companion object {
        /** Two packets of AAC. */
        const val FRAMES = 2048
    }
}
