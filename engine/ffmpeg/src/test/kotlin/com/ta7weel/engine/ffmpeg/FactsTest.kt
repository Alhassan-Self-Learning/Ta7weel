package com.ta7weel.engine.ffmpeg

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.files.FileProblem
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/** The answers are what FFprobe 9.0.3 said about the samples, shortened. */
@RunWith(AndroidJUnit4::class)
class FactsTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `a DVD has pixels that are wider than high, and half pictures`() {
        val facts = Facts.read(
            """{"streams":[{"index":0,"codec_name":"mpeg2video","codec_type":"video","width":240,"height":240,
            "sample_aspect_ratio":"4:3","pix_fmt":"yuv420p","field_order":"tt","r_frame_rate":"30/1",
            "avg_frame_rate":"30/1","disposition":{"attached_pic":0}},{"index":1,"codec_name":"mp2",
            "codec_type":"audio","sample_rate":"44100","channels":2,"bit_rate":"128000"}],
            "format":{"format_name":"mpeg","duration":"2.977578","bit_rate":"242111"}}"""
        )
        val picture = checkNotNull(facts.picture)
        assertEquals(320 to 240, picture.width to picture.height)
        assertTrue(picture.interlaced && !picture.square && facts.guessedLength)
        assertEquals("What is left without the sound", 114_111, picture.bitrate)
        assertEquals(2977L, facts.durationMs)
    }

    @Test
    fun `a cover is no video, and only known titles are read`() {
        val facts = Facts.read(
            """{"streams":[{"index":0,"codec_name":"aac","codec_type":"audio","sample_rate":"44100","channels":2,
            "tags":{"language":"und"}},{"index":1,"codec_name":"mjpeg","codec_type":"video","width":64,"height":64,
            "disposition":{"attached_pic":1}}],"format":{"format_name":"mov,mp4,m4a,3gp,3g2,mj2","duration":"3.0",
            "tags":{"TITLE":"رسالة \"one\"","comment":"private","encoder":"x","artist":"  "}}}"""
        )
        assertNull(facts.picture)
        assertEquals(1, facts.cover)
        assertEquals(mapOf("title" to "رسالة \"one\""), facts.tags)
        assertFalse(facts.guessedLength)
    }

    @Test
    fun `a video from a phone held upright is higher than wide`() {
        val facts = Facts.read(
            """{"streams":[{"index":0,"codec_name":"hevc","codec_type":"video","width":1920,"height":1080,
            "pix_fmt":"yuv420p10le","color_transfer":"smpte2084","avg_frame_rate":"0/0","r_frame_rate":"1000/1",
            "side_data_list":[{"side_data_type":"Display Matrix","rotation":-90}]}],"format":{"duration":"N/A"}}"""
        )
        val picture = checkNotNull(facts.picture)
        assertEquals(1080 to 1920, picture.width to picture.height)
        assertTrue(picture.hdr && !picture.plain)
        assertNull("A thousand pictures a second is how it counts time", picture.framesPerSecond)
        assertNull(facts.durationMs)
    }

    @Test
    fun `nonsense is an error`() {
        assertThrows(FileProblem::class.java) { Facts.read("FFmpeg") }
    }

    @Test
    fun `a TIFF with a JPEG inside is found in both kinds of byte order`() {
        for (order in listOf(ByteOrder.LITTLE_ENDIAN, ByteOrder.BIG_ENDIAN)) {
            assertEquals(7, compressionOf(tiff(order, 7)))
            assertEquals(5, compressionOf(tiff(order, 5)))
        }
        assertNull("Cut off", compressionOf(tiff(ByteOrder.BIG_ENDIAN, 7).copyOf(12)))
        assertNull("Something else", compressionOf("GIF89a and more".encodeToByteArray()))
    }

    private fun compressionOf(bytes: ByteArray): Int? {
        val file = File(folder.root, "picture").apply { writeBytes(bytes) }
        return FileChannel.open(file.toPath(), StandardOpenOption.READ).use(TiffHeader::compression)
    }

    /** One list with the width and the compression. */
    private fun tiff(order: ByteOrder, compression: Int): ByteArray = ByteBuffer.allocate(40).order(order).run {
        put((if (order == ByteOrder.BIG_ENDIAN) "MM" else "II").encodeToByteArray())
        putShort(42).putInt(8).putShort(2)
        putShort(256).putShort(3).putInt(1).putShort(64).putShort(0)
        putShort(259).putShort(3).putInt(1).putShort(compression.toShort()).putShort(0)
        array()
    }
}
