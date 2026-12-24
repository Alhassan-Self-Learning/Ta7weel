package com.ta7weel.engine.office.pages

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.RemoteException
import android.util.Log
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.files.isStorageFull
import com.ta7weel.core.model.ErrorCode
import java.io.File
import java.io.IOException

/**
 * Runs LibreOffice in a process of its own, for one document. [OfficeProcess] is the other side.
 *
 * The process ends with the document: LibreOffice cannot be stopped in any other way, and what a document did to it
 * must not reach the next one.
 */
class OfficePageService : Service() {
    private var isBusy = false

    override fun onBind(intent: Intent): IBinder = Messenger(
        Handler(Looper.getMainLooper()) { message ->
            if (message.what == MAKE_PDF && !isBusy) {
                isBusy = true
                val input = File(checkNotNull(message.data.getString(INPUT)))
                val output = File(checkNotNull(message.data.getString(OUTPUT)))
                val answerTo = message.replyTo
                // Documents with tables inside of tables go deep.
                Thread(null, { answer(answerTo, work(input, output)) }, "LibreOffice", STACK_BYTES).start()
            }
            true
        }
    ).binder

    override fun onUnbind(intent: Intent): Boolean {
        Process.killProcess(Process.myPid())
        return false
    }

    private fun work(input: File, output: File): ErrorCode? = try {
        val folder = LibreOfficeFolder(this).apply { prepare() }
        LibreOffice.start(this, folder).makePdf(input, output)
        Log.i(TAG, "Most memory: ${mostMemory()}")
        null
    } catch (e: FileProblem) {
        Log.w(TAG, e.message.orEmpty())
        e.code
    } catch (e: IOException) {
        Log.w(TAG, e.javaClass.name)
        if (e.isStorageFull()) ErrorCode.NotEnoughSpace else ErrorCode.Unknown
    } catch (e: OutOfMemoryError) {
        Log.w(TAG, e.javaClass.name)
        ErrorCode.TooLarge
    }

    /** What Android itself counted, like `312345 kB`. */
    private fun mostMemory() = File("/proc/self/status").useLines { lines ->
        lines.find { it.startsWith("VmHWM:") }?.substringAfter(':')?.trim()
    }

    private fun answer(to: Messenger, problem: ErrorCode?) {
        val message = Message.obtain(null, FINISHED)
        message.data = Bundle().apply { putString(PROBLEM, problem?.name) }
        try {
            to.send(message)
        } catch (_: RemoteException) {
            // The app is gone, and this process goes with it.
        }
    }

    internal companion object {
        const val MAKE_PDF = 1
        const val FINISHED = 2
        const val INPUT = "input"
        const val OUTPUT = "output"

        /** The name of an [ErrorCode], or nothing when the file is ready. */
        const val PROBLEM = "problem"

        private const val STACK_BYTES = 16L * 1024 * 1024
        private const val TAG = "OfficePages"
    }
}
