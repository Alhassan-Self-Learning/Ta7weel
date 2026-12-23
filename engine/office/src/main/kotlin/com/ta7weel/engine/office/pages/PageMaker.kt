package com.ta7weel.engine.office.pages

import com.ta7weel.core.files.FileProblem
import java.io.File

/** Turns an Office document into a PDF that looks like it. */
interface PageMaker {
    /** False on a phone whose kind of processor the library is not made for. */
    val isAvailable: Boolean

    /**
     * Reads [input], whose name ends like its format, and writes [output]. Throws a [FileProblem] when that does not
     * work. Cancelling stops the work at once.
     */
    suspend fun makePdf(input: File, output: File)
}
