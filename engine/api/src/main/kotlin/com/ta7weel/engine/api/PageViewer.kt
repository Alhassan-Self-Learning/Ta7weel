package com.ta7weel.engine.api

import android.graphics.Bitmap
import com.ta7weel.core.model.ErrorCode
import java.io.Closeable

/** Shows the pages of a PDF or a picture before anything is done with them. */
interface PageViewer {
    suspend fun open(input: InputRef, password: String? = null): PagesResult
}

sealed interface PagesResult {
    /** Close [file] when nobody looks at it any more. */
    data class Open(val file: PageFile) : PagesResult

    /** Only a password opens the file. [wrong] when one was given and did not fit. */
    data class Locked(val wrong: Boolean) : PagesResult

    data class Failed(val code: ErrorCode) : PagesResult
}

/** A file whose pages can be looked at. */
interface PageFile : Closeable {
    val pages: Int

    /** False when the author of the PDF allows no changes without another password. */
    val mayChange: Boolean

    /** False when the author allows no copying of what is on the pages. */
    val mayCopy: Boolean

    /** The page as it is turned in the file, on white paper. Null when it cannot be drawn. */
    suspend fun picture(page: Int, width: Int): Bitmap?
}
