package com.ta7weel.engine.ffmpeg

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.RemoteException
import android.util.Log
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.ErrorCode
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** How a command ended. Zero is success. [text] is the answer of FFprobe, or what FFmpeg complained about. */
internal data class Answer(val code: Int, val text: String) {
    val isGood get() = code == 0
}

/** The process of FFmpeg ended before it had answered. */
internal class EngineDied(message: String) : IOException(message)

/** Talks to [FfmpegService]. Every command gets a connection of its own, and the process ends some time after the last. */
internal class EngineProcess(private val context: Context) {
    private val service = ComponentName(context, FfmpegService::class.java)
    private val name = context.packageManager.getServiceInfo(service, 0).processName

    /**
     * [onTime] hears how many milliseconds of the result are done. When this is cancelled, FFmpeg is told to stop, and
     * is ended by force if it does not listen.
     *
     * @throws EngineDied when the process ended in the middle.
     */
    suspend fun run(command: Command, onTime: (Long) -> Unit = {}): Answer = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        val link = Link(onTime)
        try {
            if (!context.bindService(Intent().setComponent(service), link, FLAGS)) {
                throw EngineDied("Android did not start the process")
            }
            val door =
                withTimeoutOrNull(START_MS) { link.door.await() } ?: throw EngineDied("The process did not start")
            ask(door, link, command)
        } catch (e: EngineDied) {
            throw EngineDied(e.message.orEmpty() + whyItEnded(started))
        } finally {
            context.unbindService(link)
        }
    }

    private suspend fun ask(door: Messenger, link: Link, command: Command): Answer {
        val files = mutableListOf<ParcelFileDescriptor>()
        val id = lastId.incrementAndGet()
        try {
            command.files.values.forEach { files += open(it) }
            val request = Bundle().apply {
                putInt(FfmpegService.TOOL, command.tool.ordinal)
                putStringArray(FfmpegService.WORDS, command.words.toTypedArray())
                putIntArray(FfmpegService.PLACES, command.files.keys.toIntArray())
                putParcelableArrayList(FfmpegService.FILES, ArrayList(files))
            }
            door.tell(FfmpegService.RUN, id, link.ear, request)
        } finally {
            // The other process has its own copies by now.
            files.forEach { it.close() }
        }
        return try {
            link.end.await()
        } catch (e: CancellationException) {
            withContext(NonCancellable) { stop(door, id, link) }
            throw e
        }
    }

    private suspend fun stop(door: Messenger, id: Int, link: Link) = try {
        door.tell(FfmpegService.CANCEL, id)
        if (withTimeoutOrNull(PATIENCE_MS) { link.end.await() } == null) {
            Log.w(TAG, "FFmpeg did not stop, so its process is ended")
            processId()?.let(Process::killProcess)
            withTimeoutOrNull(PATIENCE_MS) { link.end.await() }
        }
        Unit
    } catch (_: EngineDied) {
        // That is the end that was wanted.
    }

    private fun Messenger.tell(what: Int, id: Int, ear: Messenger? = null, request: Bundle? = null) = try {
        send(
            Message.obtain(null, what, id, 0).apply {
                replyTo = ear
                data = request
            }
        )
    } catch (_: RemoteException) {
        throw EngineDied("The process is gone")
    }

    private fun open(file: CommandFile): ParcelFileDescriptor = when (file) {
        is CommandFile.Source -> try {
            context.contentResolver.openFileDescriptor(file.uri, "r") ?: throw FileNotFoundException()
        } catch (e: FileNotFoundException) {
            throw FileProblem(ErrorCode.InputUnreadable, "The file is gone", e)
        } catch (e: SecurityException) {
            throw FileProblem(ErrorCode.InputUnreadable, "The file may not be read any more", e)
        }

        is CommandFile.Own -> ParcelFileDescriptor.open(file.file, ParcelFileDescriptor.MODE_READ_ONLY)

        is CommandFile.Result -> openEmpty(file.file)
    }

    private fun openEmpty(file: File) = ParcelFileDescriptor.open(
        file,
        ParcelFileDescriptor.MODE_READ_WRITE or
            ParcelFileDescriptor.MODE_CREATE or
            ParcelFileDescriptor.MODE_TRUNCATE
    )

    internal fun processId(): Int? = context.getSystemService(ActivityManager::class.java)
        .runningAppProcesses.orEmpty().find { it.processName == name }?.pid

    /** Android remembers why a process ended, a moment after it did. */
    private suspend fun whyItEnded(since: Long): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return ""
        val manager = context.getSystemService(ActivityManager::class.java)
        repeat(LOOKS) {
            val last = manager.getHistoricalProcessExitReasons(context.packageName, 0, LOOKS)
                .firstOrNull { it.processName == name && it.timestamp >= since }
            if (last != null) return ", reason ${last.reason}, status ${last.status}"
            delay(LOOK_PAUSE_MS)
        }
        return ""
    }

    private class Link(private val onTime: (Long) -> Unit) : ServiceConnection {
        val door = CompletableDeferred<Messenger>()
        val end = CompletableDeferred<Answer>()
        val ear = Messenger(
            Handler(Looper.getMainLooper()) { message ->
                when (message.what) {
                    FfmpegService.PROGRESS -> onTime(message.data.getLong(FfmpegService.TIME))

                    FfmpegService.END -> end.complete(
                        Answer(
                            message.data.getInt(FfmpegService.CODE),
                            message.data.getString(FfmpegService.TEXT).orEmpty()
                        )
                    )
                }
                true
            }
        )

        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            door.complete(Messenger(service))
        }

        /** Android starts the process again on its own, but the command is lost. */
        override fun onServiceDisconnected(name: ComponentName) = fail()

        override fun onBindingDied(name: ComponentName) = fail()

        private fun fail() {
            val error = EngineDied("The process of FFmpeg ended")
            door.completeExceptionally(error)
            end.completeExceptionally(error)
        }
    }

    private companion object {
        const val TAG = "Ta7weelFfmpeg"

        /** The process is as important as the one of the app, which does its work in the foreground. */
        const val FLAGS = Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT
        const val START_MS = 30_000L

        /** A cancelled job has two seconds to stop. */
        const val PATIENCE_MS = 1_200L
        const val LOOKS = 5
        const val LOOK_PAUSE_MS = 100L
        val lastId = AtomicInteger()
    }
}
