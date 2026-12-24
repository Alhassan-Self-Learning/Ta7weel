package com.ta7weel.engine.office.pages

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.ErrorCode
import java.io.File
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Asks [OfficePageService] for one PDF at a time. A crash over there ends one job, and the app stays open. */
class OfficeProcess(private val context: Context, private val longest: Duration = 10.minutes) : PageMaker {
    private val turn = Mutex()

    override val isAvailable: Boolean by lazy { LibreOffice.isIn(context) }

    override suspend fun makePdf(input: File, output: File) = turn.withLock {
        val link = Link(input, output)
        try {
            if (!context.bindService(Intent(context, OfficePageService::class.java), link, Context.BIND_AUTO_CREATE)) {
                throw FileProblem(ErrorCode.Unknown, "The process for documents does not start")
            }
            val problem = withTimeoutOrNull(longest) { link.answer.await() }
                ?: throw FileProblem(ErrorCode.TooLarge, "The document takes too long")
            problem.code?.let { throw FileProblem(it, problem.message) }
            Unit
        } finally {
            context.unbindService(link)
            // The next document needs a new process, so this one has to be gone.
            withContext(NonCancellable) { withTimeoutOrNull(2.seconds) { link.gone.await() } }
        }
    }

    private class Answer(val code: ErrorCode?, val message: String = "")

    private class Link(private val input: File, private val output: File) : ServiceConnection {
        val answer = CompletableDeferred<Answer>()
        val gone = CompletableDeferred<Unit>()

        private val answers = Messenger(
            Handler(Looper.getMainLooper()) { message ->
                if (message.what == OfficePageService.FINISHED) {
                    val problem = message.data.getString(OfficePageService.PROBLEM)
                    answer.complete(
                        Answer(
                            problem?.let { name -> ErrorCode.entries.find { it.name == name } ?: ErrorCode.Unknown },
                            "LibreOffice could not do it"
                        )
                    )
                }
                true
            }
        )

        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            try {
                binder.linkToDeath({ end() }, 0)
                val message = Message.obtain(null, OfficePageService.MAKE_PDF)
                message.data = Bundle().apply {
                    putString(OfficePageService.INPUT, input.path)
                    putString(OfficePageService.OUTPUT, output.path)
                }
                message.replyTo = answers
                Messenger(binder).send(message)
            } catch (_: RemoteException) {
                end()
            }
        }

        override fun onServiceDisconnected(name: ComponentName) = end()

        override fun onBindingDied(name: ComponentName) = end()

        private fun end() {
            answer.complete(Answer(ErrorCode.Unknown, "The process for documents ended"))
            gone.complete(Unit)
        }
    }
}
