package com.ta7weel.engine.document.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadersTest {
    private fun rows(text: String) = CsvReader.read(text)

    @Test
    fun quotedCellsKeepTheirCommasQuotesAndLines() {
        val text = "a,b\n\"1,5\",\"say \"\"yes\"\"\"\n\"two\nlines\",5\" pipe\n"
        assertEquals(
            listOf(listOf("a", "b"), listOf("1,5", "say \"yes\""), listOf("two\nlines", "5\" pipe")),
            rows(text)
        )
    }

    @Test
    fun theSeparatorIsFound() {
        val expected = listOf(listOf("Name", "Price"), listOf("Dates", "1,50"), listOf("Bread", "0,75"))
        assertEquals(expected, rows("Name;Price\nDates;1,50\nBread;0,75"))
        assertEquals(expected, rows("Name\tPrice\nDates\t1,50\nBread\t0,75"))
        assertEquals(expected, rows("Name|Price\nDates|1,50\nBread|0,75"))
        assertEquals(expected, rows("sep=;\nName;Price\nDates;1,50\nBread;0,75"))
    }

    @Test
    fun oneColumnAndUnevenRowsAreTables() {
        assertEquals(listOf(listOf("a"), listOf("b")), rows("a\nb"))
        assertEquals(listOf(listOf("a", "b"), listOf("c")), rows("a,b\n\n,\nc\n"))
        assertTrue(rows("\n\n").isEmpty())
    }

    @Test
    fun aQuoteThatNeverEndsKeepsTheText() {
        assertEquals(listOf(listOf("a", "b\nc,d")), rows("a,\"b\nc,d"))
    }

    @Test
    fun tablesAreFoundInMarkdown() {
        val text = "Before\n\n| A | B |\n|---|:-:|\n| 1 | 2 \\| 3 |\n| 4 |\n\nAfter | this\n"
        assertEquals(
            listOf(
                MarkdownTables.Part.Text("Before\n"),
                MarkdownTables.Part.Table(listOf(listOf("A", "B"), listOf("1", "2 | 3"), listOf("4", ""))),
                MarkdownTables.Part.Text("\nAfter | this\n")
            ),
            MarkdownTables.split(text)
        )
    }

    @Test
    fun whatIsInACodeBlockOrUnderAHeadingIsNoTable() {
        for (text in listOf("```\na | b\n--|--\n1 | 2\n```", "Heading\n---\ntext", "a | b\n---\ntext")) {
            assertEquals(text, listOf(MarkdownTables.Part.Text(text)), MarkdownTables.split(text))
        }
    }

    @Test
    fun columnsShareThePage() {
        fun widths(vararg natural: Float) = TableWriter.columnGroups(natural.toList(), 400f)
        assertEquals(listOf(listOf(150f, 250f)), widths(100f, 200f).map { group -> group.map { it.width } })
        assertEquals(listOf(listOf(60f, 170f, 170f)), widths(60f, 260f, 260f).map { group -> group.map { it.width } })
        val many = widths(*FloatArray(20) { 100f })
        assertEquals((0 until 20).toList(), many.flatten().map { it.index })
        assertTrue(many.all { group -> group.sumOf { it.width.toDouble() } <= 400.0 })
    }
}
