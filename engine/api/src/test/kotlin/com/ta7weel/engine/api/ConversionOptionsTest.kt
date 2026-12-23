package com.ta7weel.engine.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ConversionOptionsTest {
    @Test
    fun `every choice survives being stored`() {
        val all = ConversionOptions(
            quality = Quality.Small,
            longestSide = 1600,
            maxBytes = 5_000_000_000,
            turn = Turn.Left,
            keepLocation = true,
            keepDetails = true,
            shortestSide = 720,
            videoCodec = VideoCodec.Hevc,
            mute = true,
            trim = Trim(1_500, 90_000),
            keepHdr = true
        )
        assertEquals(all, ConversionOptions.fromJson(all.toJson()))
        assertEquals(ConversionOptions(), ConversionOptions.fromJson(ConversionOptions().toJson()))
        val open = ConversionOptions(trim = Trim(0))
        assertEquals("To the end", open, ConversionOptions.fromJson(open.toJson()))
    }

    @Test
    fun `the options of another kind of job are not mistaken for a conversion`() {
        assertNull(ConversionOptions.fromJson("{}"))
        assertNull(ConversionOptions.fromJson("""{"url":"https://example.org"}"""))
        assertNull(ConversionOptions.fromJson("no JSON at all"))
    }

    @Test
    fun `what an older version stored still works, and nonsense keeps nothing private`() {
        assertEquals(
            ConversionOptions(quality = Quality.Balanced),
            ConversionOptions.fromJson("""{"conversion":1,"quality":"Balanced"}""")
        )
        assertEquals(
            ConversionOptions(),
            ConversionOptions.fromJson(
                """{"conversion":1,"quality":"?","longest_side":-5,"max_bytes":1,"turn":45,"keep_location":"maybe"}"""
            )
        )
        assertEquals(
            ConversionOptions(trim = Trim(5_000)),
            ConversionOptions.fromJson(
                """{"conversion":1,"video_codec":"VP8","shortest_side":3,"trim_start_ms":5000,"trim_end_ms":4000}"""
            )
        )
    }

    @Test
    fun `sizes that make no picture are refused`() {
        assertThrows(IllegalArgumentException::class.java) { ConversionOptions(longestSide = 0) }
        assertThrows(IllegalArgumentException::class.java) { ConversionOptions(maxBytes = 10) }
        assertThrows(IllegalArgumentException::class.java) { ConversionOptions(shortestSide = 2) }
        assertThrows(IllegalArgumentException::class.java) { Trim(5, 5) }
    }
}
