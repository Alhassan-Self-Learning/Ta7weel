package com.ta7weel.engine.document.text

/** Reads tables as programs write them: with commas, semicolons or tabs, and with quotes around text that has them. */
internal object CsvReader {
    private val separators = listOf(',', ';', '\t', '|')
    private const val SAMPLE_LINES = 20

    /** [checkStop] is called now and then, and throws when the work was cancelled. */
    fun read(text: String, checkStop: () -> Unit = {}): List<List<String>> {
        // Excel can name the separator in a line of its own.
        val named = Regex("^sep=(.)\\n", RegexOption.IGNORE_CASE).find(text)
        val content = if (named == null) text else text.substring(named.range.last + 1)
        val separator = named?.groupValues?.get(1)?.single() ?: findSeparator(content)
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var index = 0
        fun endCell() {
            row += cell.toString().trim()
            cell.clear()
        }
        fun endRow() {
            endCell()
            if (row.any { it.isNotEmpty() }) rows += row
            row = mutableListOf()
        }
        while (index < content.length) {
            if (index and 0xFFFF == 0) checkStop()
            val character = content[index]
            when {
                quoted && character == '"' && content.getOrNull(index + 1) == '"' -> {
                    cell.append('"')
                    index++
                }

                quoted && character == '"' -> quoted = false

                quoted -> cell.append(character)

                // A quote in the middle of a cell, as in 5" pipe, is only a sign.
                character == '"' && cell.isBlank() -> {
                    cell.clear()
                    quoted = true
                }

                character == separator -> endCell()

                character == '\n' -> endRow()

                else -> cell.append(character)
            }
            index++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) endRow()
        return rows
    }

    /** The one that most lines have, and the same number of times. */
    private fun findSeparator(text: String): Char {
        val lines = outsideQuotes(text).lineSequence().filter { it.isNotBlank() }.take(SAMPLE_LINES).toList()
        return separators.maxByOrNull { separator ->
            val counts = lines.map { line -> line.count { it == separator } }
            val usual =
                counts.filter { it > 0 }.groupingBy { it }.eachCount().maxByOrNull { it.value } ?: return@maxByOrNull 0
            usual.value * 100 + usual.key
        } ?: ','
    }

    private fun outsideQuotes(text: String): String {
        var quoted = false
        return text.take(SAMPLE_LINES * 2_000).filter { character ->
            if (character == '"') quoted = !quoted
            !quoted && character != '"'
        }
    }
}
