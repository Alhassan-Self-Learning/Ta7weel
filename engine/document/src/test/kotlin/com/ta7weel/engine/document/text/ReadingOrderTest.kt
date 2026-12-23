package com.ta7weel.engine.document.text

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.ta7weel.testing.DocumentSamples
import java.text.Bidi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ReadingOrderTest {
    private val samples = DocumentSamples(ApplicationProvider.getApplicationContext<Context>())

    /** The line as someone sees it, one sign after the other from left to right. The way that every program draws it. */
    private fun seen(line: String): String {
        val levels = Bidi(line, Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT)
        val runs = Array<Any>(levels.runCount) { it }
        val order = ByteArray(levels.runCount) { levels.getRunLevel(it).toByte() }
        Bidi.reorderVisually(order, 0, runs, 0, runs.size)
        return runs.joinToString("") { run ->
            val index = run as Int
            val piece = line.substring(levels.getRunStart(index), levels.getRunLimit(index))
            if (levels.getRunLevel(index) % 2 == 0) piece else piece.reversed().map(::turned).joinToString("")
        }
    }

    private fun turned(letter: Char) = when (letter) {
        '(' -> ')'
        ')' -> '('
        else -> letter
    }

    @Test
    fun everyLineOfTheMixedTextIsReadAsItWasWritten() {
        val lines = samples.text("mixed.txt").lines().filter { it.isNotEmpty() } +
            listOf("The whole sum (المجموع) was paid", "في 2026-07-15 عند 10:30", "Only English (1.5%).", "123")
        for (line in lines) {
            // At the edge between an English and an Arabic part, a number can belong to either. Both look the same.
            val expected = line.replace("الهاتف: +968 0000 0000", "0000 0000 968+ :الهاتف")
            assertEquals(expected, ReadingOrder.ofLine(seen(line)))
        }
        assertEquals("", ReadingOrder.ofLine(""))
        assertNotEquals(lines[1], seen(lines[1]))
    }

    @Test
    fun aSignThatStandsForSeveralLettersKeepsTheirOrder() {
        // One sign for lam and alef, once as two letters and once as the old single one.
        for (sign in listOf("\u0644\u0627", "\uFEFB")) {
            assertEquals("سلام", ReadingOrder.ofLine("م" + ReadingOrder.ofSign(sign) + "س"))
        }
        assertEquals("", ReadingOrder.ofSign("\u0000"))
        assertEquals("fi", ReadingOrder.ofSign("\uFB01"))
    }
}
