package com.ta7weel.engine.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
            keepHdr = true,
            framesPerSecond = 10,
            moving = true,
            pictureMs = 2_000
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

    @Test
    fun `the choices for a document survive as well`() {
        val pages = List(999) { PagePick(0, it) } + PagePick(1, 4, Turn.Left, startsFile = true) + PagePick(1, 3)
        val document = DocumentOptions(
            paper = Paper.Letter,
            margin = PageMargin.None,
            detail = PageDetail.Print,
            everyPage = true,
            pages = pages,
            passwordKeys = listOf(null, "a-key")
        )
        val all = ConversionOptions(document = document)
        assertEquals(all, ConversionOptions.fromJson(all.toJson()))
    }

    @Test
    fun `pages are written as runs`() {
        fun assertWritten(text: String, vararg picks: PagePick) {
            assertEquals(text, PagePicks.encode(picks.toList()))
            assertEquals(picks.toList(), PagePicks.decode(text))
        }
        assertWritten("0:0-2,1:0", PagePick(0, 0), PagePick(0, 1), PagePick(0, 2), PagePick(1, 0))
        assertWritten("0:2,0:1,0:0", PagePick(0, 2), PagePick(0, 1), PagePick(0, 0))
        assertWritten("0:0-1r90,0:2", PagePick(0, 0, Turn.Right), PagePick(0, 1, Turn.Right), PagePick(0, 2))
        assertWritten("0:0,|0:1-2", PagePick(0, 0), PagePick(0, 1, startsFile = true), PagePick(0, 2))
        assertWritten("0:5,0:5", PagePick(0, 5), PagePick(0, 5))
    }

    @Test
    fun `a list of pages that makes no sense is not guessed`() {
        for (pages in listOf("0", "0:5-2", "0:1r45", "0:0-9999999", "x")) {
            assertNull(pages, ConversionOptions.fromJson("""{"conversion":1,"document":{"pages":"$pages"}}"""))
        }
    }

    @Test
    fun `a password is never part of the options`() {
        val passwords = Passwords()
        val key = passwords.keep("secret-word")
        val stored = ConversionOptions(document = DocumentOptions(passwordKeys = listOf(key))).toJson()
        assertFalse("secret-word" in stored)
        assertEquals("secret-word", passwords.find(key))
        assertNull(Passwords().find(key))
    }
}
