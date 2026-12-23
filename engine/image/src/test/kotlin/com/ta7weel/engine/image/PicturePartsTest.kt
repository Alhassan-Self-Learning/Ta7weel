package com.ta7weel.engine.image

import android.graphics.Bitmap
import android.graphics.Color
import android.util.Size
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.ErrorCode
import java.nio.ByteBuffer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class PicturePartsTest {
    @Test
    fun `the search ends at the best quality that fits`() = runTest {
        val tried = mutableListOf<Int>()
        var kept = 0
        val found = SizeSearch(maxBytes = 70_500).findQuality(
            40..95,
            write = { quality -> quality * 1000L.also { tried += quality } },
            keep = { kept = tried.last() }
        )
        assertTrue(found)
        assertTrue("Kept $kept after $tried", kept in 67..70)
        assertTrue("$tried", tried.size <= SizeSearch.MAX_TRIES)
    }

    @Test
    fun `the search says when nothing fits, and then makes the picture smaller until it does`() = runTest {
        val search = SizeSearch(maxBytes = 10_000)
        assertFalse(search.findQuality(40..95, write = { 500_000L + it }, keep = { error("Too large to keep") }))
        var size = Size(4000, 3000)
        var tries = 0
        do {
            size = search.shrink(size)
            tries++
        } while (!search.fits(size.width * size.height / 15L))
        assertTrue("$size after $tries", tries <= 5)
        assertEquals(4 / 3.0, size.width.toDouble() / size.height, 0.05)
        assertTrue("$size is much smaller than it had to be", size.width * size.height / 15 > 5_000)
    }

    @Test
    fun `a format without quality is tried once`() = runTest {
        var tries = 0
        SizeSearch(maxBytes = 1000).findQuality(100..100, write = { 5000L.also { tries++ } }, keep = {})
        assertEquals(1, tries)
    }

    @Test
    fun `large pictures wait for each other and small ones run together`() = runTest {
        val memory = PictureMemory(limit = 100)
        val log = mutableListOf<String>()
        val gates = List(3) { CompletableDeferred<Unit>() }
        listOf(40L, 60L, 80L).forEachIndexed { index, bytes ->
            launch {
                memory.hold(bytes) {
                    log += "start $index"
                    gates[index].await()
                }
                log += "end $index"
            }
        }
        runCurrent()
        assertEquals(listOf("start 0", "start 1"), log)
        gates[0].complete(Unit)
        runCurrent()
        assertEquals(listOf("start 0", "start 1", "end 0"), log)
        gates[1].complete(Unit)
        gates[2].complete(Unit)
        runCurrent()
        assertEquals("end 2", log.last())
    }

    @Test
    fun `memory comes back when a waiting picture is cancelled or one fails`() = runTest {
        val memory = PictureMemory(limit = 100)
        val gate = CompletableDeferred<Unit>()
        val first = launch { memory.hold(80) { gate.await() } }
        val waiting = launch { memory.hold(80) { error("Must not start") } }
        runCurrent()
        waiting.cancel()
        first.cancel()
        runCurrent()
        val broken = runCatching { memory.hold(100) { error("Broken") } }
        assertTrue(broken.isFailure)
        assertEquals("ran", memory.hold(100) { "ran" })
        val refused = runCatching { memory.hold(101) {} }.exceptionOrNull()
        assertEquals(ErrorCode.TooLarge, (refused as FileProblem).code)
    }

    @Test
    fun `the estimate counts what is open at the same time`() {
        val photo = Size(8000, 6000)
        fun needed(target: Size = photo, camera: Boolean = false, turned: Boolean = false, writer: Double = 0.0) =
            PictureMemory.needed(photo, target, camera, turned, mayShrink = false, writer) / 1_000_000
        assertEquals(192, needed())
        assertEquals("Both ways up", 384, needed(turned = true))
        assertEquals("Turned by Android while reading", 384, needed(camera = true))
        assertEquals("One after the other", 384, needed(camera = true, turned = true))
        assertEquals("WebP's own copies", 408, needed(writer = 4.5))
        // Read at a quarter of the width, and then scaled.
        assertEquals(24, needed(target = Size(2000, 1500)))
    }

    @Test
    fun `tiles cover the whole picture`() {
        val large = gridFor(8000, 6000, block = 32) { _, _ -> true }
        assertEquals(listOf(12, 16, 512, 512), large.run { listOf(rows, columns, tileWidth, tileHeight) })
        assertTrue(large.isGrid)
        val small = gridFor(200, 100, block = 32) { _, _ -> true }
        assertEquals(listOf(1, 1, 224, 100), small.run { listOf(rows, columns, tileWidth, tileHeight) })
        assertFalse(small.isGrid)
        val tooSmall = gridFor(20, 10, block = 32) { _, _ -> false }
        assertEquals(listOf(1, 1, 512, 512), tooSmall.run { listOf(rows, columns, tileWidth, tileHeight) })
        assertTrue(tooSmall.isGrid)
        assertTrue("No encoder takes half a row of colour", gridFor(200, 101, block = 32) { _, _ -> true }.isGrid)
    }

    @Test
    fun `the last pixels go on beyond the edge`() {
        val picture = Bitmap.createBitmap(6, 6, Bitmap.Config.ARGB_8888)
        picture.eraseColor(Color.BLACK)
        for (y in 0 until 6) picture.setPixel(5, y, Color.WHITE)
        val tile = TilePixels(4, 4)
        tile.load(picture, 4, 4)
        val bright = ByteBuffer.allocate(16)
        tile.copyBrightness(bright, rowStride = 4, pixelStride = 1)
        val row = byteArrayOf(0, -1, -1, -1)
        assertArrayEquals(row + row + row + row, bright.array())
    }

    @Test
    fun `colours become what the standard says, whatever layout the encoder wants`() {
        // Y, Cb and Cr of BT.601 with the full range.
        val colors = mapOf(
            Color.WHITE to Triple(255, 128, 128),
            Color.BLACK to Triple(0, 128, 128),
            Color.RED to Triple(76, 85, 255),
            Color.GREEN to Triple(150, 44, 21),
            Color.BLUE to Triple(29, 255, 107)
        )
        for ((color, expected) in colors) {
            val picture = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
            val tile = TilePixels(4, 4).apply { load(picture, 0, 0) }
            val bright = ByteBuffer.allocate(6 * 4).also { tile.copyBrightness(it, rowStride = 6, pixelStride = 1) }
            val blue = ByteBuffer.allocate(8).also {
                tile.copyColor(it, rowStride = 4, pixelStride = 2, TilePixels.BLUE)
            }
            val red = ByteBuffer.allocate(4).also { tile.copyColor(it, rowStride = 2, pixelStride = 1, TilePixels.RED) }
            val found = listOf(bright[6 * 3 + 3], blue[4 + 2], red[3]).map { (it.toInt() and 0xFF).toDouble() }
            assertEquals(Integer.toHexString(color), expected.first.toDouble(), found[0], 1.0)
            assertEquals(Integer.toHexString(color), expected.second.toDouble(), found[1], 1.0)
            assertEquals(Integer.toHexString(color), expected.third.toDouble(), found[2], 1.0)
            assertEquals("Between the values", 0, blue[1].toInt())
        }
    }

    @Test
    fun `the block with details is found between the other parts of a file`() {
        fun part(marker: Int, content: ByteArray) =
            byteArrayOf(-1, marker.toByte(), 0, (content.size + 2).toByte()) + content
        val details = "Exif\u0000\u0000values".encodeToByteArray()
        val start = byteArrayOf(-1, 0xD8.toByte())
        val other = part(0xE0, byteArrayOf(1, 2, 3)) + part(0xE1, "http://ns.adobe.com".encodeToByteArray())
        assertArrayEquals(details, PictureDetails.findBlock(start + other + part(0xE1, details)))
        assertNull(PictureDetails.findBlock(start + other + part(0xDA, details)))
        assertNull("Longer than the file", PictureDetails.findBlock(start + part(0xE1, details).copyOf(9)))
        assertNull(PictureDetails.findBlock(ByteArray(0)))
    }

    @Test
    fun `a size never becomes empty`() {
        assertEquals(Size(1000, 1), Size(10_000, 3).fitInto(1000))
        assertEquals(Size(300, 200), Size(300, 200).fitInto(null))
        assertThrows(IllegalStateException::class.java) { SizeSearch(10).shrink(Size(1, 1)) }
    }
}
