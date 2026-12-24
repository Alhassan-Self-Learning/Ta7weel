package com.ta7weel.engine.ffmpeg

import android.net.Uri
import java.io.File

/** A file that a command reads or writes. */
internal sealed interface CommandFile {
    /** The file of the user. */
    data class Source(val uri: Uri) : CommandFile

    /** Something this engine wrote before. */
    data class Own(val file: File) : CommandFile

    data class Result(val file: File) : CommandFile
}

internal enum class Tool {
    /** Converts. */
    FFmpeg,

    /** Looks into a file and answers with JSON. */
    FFprobe
}

/**
 * What FFmpeg is asked to do, as a list of words. There is no command line that a strange text could break out of.
 *
 * Files are opened by the app itself, and FFmpeg gets their numbers. [files] says at which places in [words] those
 * go. So FFmpeg never sees the name of a file of the user. The only path it gets is the one of [Builder.tell].
 */
internal class Command private constructor(val tool: Tool, val words: List<String>, val files: Map<Int, CommandFile>) {
    class Builder(private val tool: Tool) {
        private val words = mutableListOf<String>()
        private val files = mutableMapOf<Int, CommandFile>()

        fun add(vararg more: String) = apply { words += more }

        /** [options] come before the file, which is where FFmpeg looks for what belongs to it. */
        fun read(file: CommandFile, vararg options: String) = apply {
            add(*options)
            number(file)
            add("-i", ANY_FILE)
        }

        fun write(file: File, format: String) = apply {
            add("-f", format)
            number(CommandFile.Result(file))
            add(ANY_FILE)
        }

        /**
         * FFmpeg writes the time of each picture into this file, in seconds, before it encodes the picture. An animated
         * WebP comes out as one piece at the very end, and until then FFmpeg would report nothing.
         */
        fun tell(steps: File) = add("-stats_enc_pre:v", steps.path, "-stats_enc_pre_fmt:v", "{t}")

        private fun number(file: CommandFile) {
            add("-fd", "")
            files[words.lastIndex] = file
        }

        fun build() = Command(tool, words.toList(), files.toMap())
    }

    /** For logs and tests. */
    override fun toString() = words.mapIndexed { index, word ->
        when (val file = files[index]) {
            null -> word
            is CommandFile.Source -> "<source>"
            is CommandFile.Own -> "<${file.file.name}>"
            is CommandFile.Result -> "<result>"
        }
    }.joinToString(" ")

    private companion object {
        /** The address of a file that is open already. */
        const val ANY_FILE = "fd:"
    }
}
