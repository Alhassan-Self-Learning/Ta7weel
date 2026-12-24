package com.ta7weel.engine.media

import android.graphics.Color
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.opengl.GLES20
import android.os.Build
import android.system.ErrnoException
import android.system.Os
import android.util.Log
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.UnstableApi
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.abs

// What this device does without the engine. An emulator has faults of its own, and these tell them from ours.

/**
 * How the graphics of this device show a decoded video with 10 bits, in the four corners. Null when it has little to
 * do with the video: on newer emulators every such picture is the same grey. [sameWithEightBits] holds the same
 * numbers in the form that every device can show.
 */
internal fun colorsOfTenBits(video: File, sameWithEightBits: File): List<Int>? {
    val colors = shownColors(video)
    val seen = colors.map(::parts)
    val expected = shownColors(sameWithEightBits).map(::parts)
    Log.i("Ta7weelTiming", "Android ${Build.VERSION.SDK_INT} alone draws ${video.name} as $seen, 8 bits as $expected")
    return colors.takeIf { seen.flatten().zip(expected.flatten()).all { (one, other) -> abs(one - other) <= 16 } }
}

private fun parts(color: Int) = listOf(Color.red(color), Color.green(color), Color.blue(color))

/** The colours in the corners of [video] when graphics draw it, as they do for every video that is encoded again. */
@OptIn(UnstableApi::class)
private fun shownColors(video: File): List<Int> {
    val display = GlUtil.getDefaultEglDisplay()
    val graphics = GlUtil.createEglContext(display)
    GlUtil.createFocusedPlaceholderEglSurface(graphics, display)
    val external = GlUtil.createExternalTexture()
    val texture = SurfaceTexture(external)
    val surface = Surface(texture)
    try {
        showFirstPicture(video, surface)
        // The picture arrives a moment after the decoder gave it away.
        val deadline = System.nanoTime() + 20_000_000_000
        while (texture.timestamp == 0L && System.nanoTime() < deadline) {
            Thread.sleep(50)
            texture.updateTexImage()
        }
        check(texture.timestamp != 0L) { "${video.name} was not drawn" }
        return drawnCorners(external)
    } finally {
        surface.release()
        texture.release()
        GlUtil.destroyEglContext(display, graphics)
    }
}

/** What this process has open, by kind: files, connections, memory that it shares with Android. */
internal fun openHandles(): Map<String, Int> = File("/proc/self/fd").listFiles().orEmpty()
    .mapNotNull { handle ->
        try {
            Os.readlink(handle.path)
        } catch (_: ErrnoException) {
            // It was only open for this list.
            null
        }
    }
    .groupingBy { it.replace(Regex("\\d+"), "#") }.eachCount()

/** Which kinds of handles there are at least [least] more of, since [before]. */
internal fun Map<String, Int>.grownSince(before: Map<String, Int>, least: Int): Map<String, Int> =
    mapValues { (kind, count) -> count - (before[kind] ?: 0) }.filterValues { it >= least }

/** Starts graphics on a thread of their own and ends them properly, as is done for each video. */
@OptIn(UnstableApi::class)
internal fun startAndEndGraphics() {
    var problem: Throwable? = null
    val thread = Thread {
        val display = GlUtil.getDefaultEglDisplay()
        val graphics = GlUtil.createEglContext(display)
        val surface = GlUtil.createFocusedPlaceholderEglSurface(graphics, display)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glFinish()
        GlUtil.destroyEglSurface(display, surface)
        GlUtil.destroyEglContext(display, graphics)
    }
    thread.setUncaughtExceptionHandler { _, e -> problem = e }
    thread.start()
    thread.join()
    problem?.let { throw it }
}

/** What Android itself says about the pictures of [video]. */
internal fun hasDecoderFor(video: File): Boolean {
    val extractor = MediaExtractor()
    try {
        return MediaCodecList(MediaCodecList.REGULAR_CODECS).findDecoderForFormat(extractor.openPictures(video)) != null
    } finally {
        extractor.release()
    }
}

private fun MediaExtractor.openPictures(video: File): MediaFormat {
    setDataSource(video.path)
    val track = (0 until trackCount).first {
        getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("video/")
    }
    selectTrack(track)
    return getTrackFormat(track)
}

private fun showFirstPicture(video: File, surface: Surface) {
    val extractor = MediaExtractor()
    val format = extractor.openPictures(video)
    // Android's own decoder, because the emulator's fails on Android 17.
    val type = checkNotNull(format.getString(MediaFormat.KEY_MIME))
    val own = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
        .firstOrNull { !it.isEncoder && it.isSoftwareOnly && type in it.supportedTypes }
    val codec = own?.let { MediaCodec.createByCodecName(it.name) } ?: MediaCodec.createDecoderByType(type)
    try {
        codec.configure(format, surface, null, 0)
        codec.start()
        val info = MediaCodec.BufferInfo()
        var shown = false
        while (!shown) {
            val input = codec.dequeueInputBuffer(10_000)
            if (input >= 0) {
                val size = extractor.readSampleData(checkNotNull(codec.getInputBuffer(input)), 0)
                check(size >= 0) { "No picture came out of ${video.name}" }
                // Zero would look like no picture.
                codec.queueInputBuffer(input, 0, size, extractor.sampleTime + 1_000, 0)
                extractor.advance()
            }
            val output = codec.dequeueOutputBuffer(info, 10_000)
            if (output >= 0) {
                codec.releaseOutputBuffer(output, true)
                shown = true
            }
        }
    } finally {
        codec.release()
        extractor.release()
    }
}

@OptIn(UnstableApi::class)
private fun drawnCorners(external: Int): List<Int> {
    val size = 100
    GlUtil.focusFramebufferUsingCurrentContext(
        GlUtil.createFboForTexture(GlUtil.createTexture(size, size, false)),
        size,
        size
    )
    val program = GlProgram(
        """
            attribute vec4 aPosition;
            varying vec2 vPlace;
            void main() {
              gl_Position = aPosition;
              vPlace = aPosition.xy * 0.5 + 0.5;
            }
        """,
        """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform samplerExternalOES uPicture;
            varying vec2 vPlace;
            void main() {
              gl_FragColor = texture2D(uPicture, vPlace);
            }
        """
    )
    program.use()
    program.setBufferAttribute(
        "aPosition",
        GlUtil.getNormalizedCoordinateBounds(),
        GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
    )
    program.setSamplerTexIdUniform("uPicture", external, 0)
    program.bindAttributesAndUniforms()
    GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    val pixel = ByteBuffer.allocateDirect(4)
    return listOf(25 to 20, 75 to 20, 25 to 80, 75 to 80).map { (x, y) ->
        pixel.clear()
        GLES20.glReadPixels(x, y, 1, 1, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixel)
        GlUtil.checkGlError()
        Color.rgb(pixel.get(0).toInt() and 0xFF, pixel.get(1).toInt() and 0xFF, pixel.get(2).toInt() and 0xFF)
    }
}
