package com.ta7weel.core.files

import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

private const val BUFFER_BYTES = 256 * 1024

/** Copies everything and stops at once when the job is cancelled. [onBytes] gets the total so far. */
internal suspend fun InputStream.copyAll(output: OutputStream, onBytes: (Long) -> Unit): Long {
    val buffer = ByteArray(BUFFER_BYTES)
    var total = 0L
    while (true) {
        currentCoroutineContext().ensureActive()
        val read = read(buffer)
        if (read < 0) return total
        output.write(buffer, 0, read)
        total += read
        onBytes(total)
    }
}
