package com.ta7weel.core.jobs

import com.ta7weel.core.files.InputFile
import com.ta7weel.core.files.StagingArea
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Copies inputs to staging while they can still be read.
 *
 * The copies outlive the screen that started them. When the app is killed in between, only the address of the
 * input is left. The job then pauses and says so, unless the address still works.
 */
internal class InputCopies(private val staging: StagingArea, private val scope: CoroutineScope) {
    private class Copy(val work: Deferred<Unit>, val streams: Collection<InputStream>)

    private val running = ConcurrentHashMap<String, Copy>()

    /** One after the other. That is no slower, and the first job gets its input first. */
    private val turn = Mutex()

    /** Takes over the open streams, and closes them whatever happens. */
    fun start(jobId: String, inputs: List<Pair<InputFile, InputStream>>) {
        val streams = inputs.map { it.second }
        val work = scope.async {
            turn.withLock {
                val folder = staging.folder(jobId)
                inputs.forEachIndexed { place, (input, stream) ->
                    folder.copyIn(input, stream, place.takeIf { inputs.size > 1 })
                }
            }
        }
        running[jobId] = Copy(work, streams)
        work.invokeOnCompletion { streams.forEach(::close) }
    }

    /** Returns when the copy is complete, or throws the reason why there is none. */
    suspend fun await(jobId: String) {
        val copy = running[jobId] ?: return
        try {
            copy.work.await()
        } finally {
            // Still running when only the job was paused. A failure is reported once, and then the address is tried.
            if (copy.work.isCompleted) running.remove(jobId, copy)
        }
    }

    /** Call before the staging folder of a job is deleted. */
    suspend fun cancel(jobId: String) {
        val copy = running.remove(jobId) ?: return
        copy.work.cancel()
        // The other app may never send the rest. Closing ends a read that waits for it.
        copy.streams.forEach(::close)
        copy.work.join()
    }

    private fun close(stream: InputStream) {
        try {
            stream.close()
        } catch (_: IOException) {
            // There is nothing left to save from it.
        }
    }
}
