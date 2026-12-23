package com.ta7weel.engine.media

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessingPipeline
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.media3.common.util.UnstableApi
import com.google.common.collect.ImmutableList
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(UnstableApi::class)
class SilentEndTest {
    @Test
    fun `every sample stays, and silence follows`() = check(1)

    /** Behind another processor, the end is announced more than once. */
    @Test
    fun `the silence comes once from each of two`() = check(2)

    private fun check(processors: Int) {
        val pipeline = AudioProcessingPipeline(ImmutableList.copyOf(List(processors) { SilentEnd() }))
        pipeline.configure(AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT))
        pipeline.flush(StreamMetadata.DEFAULT)
        val heard = ByteArrayOutputStream()
        fun drain() {
            while (true) {
                val output = pipeline.output
                if (!output.hasRemaining()) return
                heard.write(ByteArray(output.remaining()).also(output::get))
                check(heard.size() < 100_000) { "It never ends" }
            }
        }

        val sound = ByteArray(3 * 4000) { (it % 100 + 1).toByte() }
        for (start in sound.indices step 4000) {
            val part = ByteBuffer.allocateDirect(4000).order(ByteOrder.nativeOrder())
            part.put(sound, start, 4000).flip()
            pipeline.queueInput(part)
            // The last part is still inside when the end is announced.
            if (start < 8000) drain()
        }
        pipeline.queueEndOfStream()
        drain()

        assertTrue(pipeline.isEnded)
        val all = heard.toByteArray()
        assertArrayEquals(sound, all.copyOf(sound.size))
        assertEquals(processors * SilentEnd.FRAMES * 4, all.size - sound.size)
        assertTrue(all.drop(sound.size).all { it == 0.toByte() })
    }
}
