package com.ta7weel.feature.convert

import android.graphics.Bitmap
import android.util.LruCache
import com.ta7weel.core.files.InputFile
import com.ta7weel.engine.api.InputRef
import com.ta7weel.engine.api.PageFile
import com.ta7weel.engine.api.PageViewer
import com.ta7weel.engine.api.PagesResult
import com.ta7weel.engine.api.Passwords
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** The files whose pages are on the screen. Close it when the user has seen enough. */
internal class OpenFiles(
    private val files: List<InputFile>,
    private val viewer: PageViewer,
    private val passwords: Passwords
) {
    private val open = arrayOfNulls<PageFile>(files.size)

    /** What the job gets to know of each password. */
    val passwordKeys = arrayOfNulls<String>(files.size)

    private val pictures = object : LruCache<Pair<Int, Int>, Bitmap>(MOST_PICTURE_BYTES) {
        override fun sizeOf(key: Pair<Int, Int>, value: Bitmap) = value.byteCount
    }
    private var isClosed = false

    suspend fun open(file: Int, password: String? = null): FileState {
        val input = InputRef(files[file].uri, checkNotNull(files[file].format))
        return when (val result = viewer.open(input, password)) {
            is PagesResult.Failed -> FileState.Failed(result.code)

            is PagesResult.Locked -> FileState.Locked(result.wrong)

            is PagesResult.Open -> {
                val before = open[file]
                open[file] = result.file
                if (isClosed) close() else before?.let(::close)
                if (password != null) passwordKeys[file] = passwords.keep(password)
                FileState.Open(result.file.pages, result.file.mayChange, result.file.mayCopy, password != null)
            }
        }
    }

    /** The page without the turn that the user gave it. Null when it cannot be drawn. */
    suspend fun picture(file: Int, page: Int, width: Int): Bitmap? = pictures[file to page]
        ?: open[file]?.picture(page, width)?.also { pictures.put(file to page, it) }

    fun close() {
        isClosed = true
        open.forEachIndexed { index, file ->
            file?.let(::close)
            open[index] = null
        }
        pictures.evictAll()
    }

    /** A page may be being drawn, and the screen should not wait for it. */
    private fun close(file: PageFile) {
        CoroutineScope(Dispatchers.IO).launch { file.close() }
    }

    private companion object {
        const val MOST_PICTURE_BYTES = 24 * 1024 * 1024
    }
}
