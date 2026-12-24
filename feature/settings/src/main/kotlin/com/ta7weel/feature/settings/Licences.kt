package com.ta7weel.feature.settings

import android.content.res.AssetManager
import androidx.compose.runtime.Immutable

/** A work by others that is inside the app. [texts] are the names of its licence files. */
@Immutable
internal data class Library(val name: String, val licence: String, val texts: List<String>)

/**
 * The libraries and their licences, which come with the app as files. The build compares the list with what it puts
 * into the app.
 */
internal class Licences(private val assets: AssetManager) {
    fun libraries(): List<Library> = lines("libraries").filter { it.isNotBlank() && !it.startsWith("#") }.map { line ->
        val (name, licence, texts) = line.split('|').map { it.trim() }
        Library(name, licence, texts.split(',').map { it.trim() })
    }

    /** In parts of a few lines, because a list draws only those on the screen. */
    fun paragraphs(texts: List<String>): List<String> = texts.flatMap { name ->
        lines(name).joinToString("\n") { it.trim() }.split(emptyLines).map(::unwrapped)
    }.filter { it.isNotBlank() }

    /** The files are cut into lines of about 75 letters, which are longer than those of a phone. */
    private fun unwrapped(paragraph: String): String = buildString {
        var before = 0
        for (line in paragraph.trim().lines()) {
            if (isNotEmpty()) append(if (before >= FULL_LINE) ' ' else '\n')
            append(line)
            before = line.length
        }
    }

    private fun lines(name: String) = assets.open("licenses/$name.txt").bufferedReader().use { it.readLines() }

    companion object {
        /** The licence of Ta7weel itself. */
        const val OWN = "gpl-3.0"
        private const val FULL_LINE = 50
        private val emptyLines = Regex("\n{2,}")
    }
}
