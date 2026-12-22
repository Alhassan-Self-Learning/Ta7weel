package com.ta7weel.core.files

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import com.ta7weel.core.model.FileFormat
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Assert.assertTrue

/** Starts to publish a file and kills its own process on the way, as Android does when it needs the memory. */
class DyingPublisherService : Service() {
    override fun onBind(intent: Intent): IBinder = Messenger(
        Handler(Looper.getMainLooper()) { message: Message ->
            val data = message.data
            val file = File(checkNotNull(data.getString(FILE)))
            val dieAt = data.getLong(DIE_AT)
            val finished = FinishedFile(file, checkNotNull(data.getString(NAME)), FileFormat.Mp4)
            val folder = data.getString(FOLDER)?.let(Uri::parse)
            CoroutineScope(Dispatchers.IO).launch {
                Publisher(this@DyingPublisherService).publish(finished, folder) { copied ->
                    if (copied >= dieAt) Process.killProcess(Process.myPid())
                }
            }
            true
        }
    ).binder

    companion object {
        private const val FILE = "file"
        private const val NAME = "name"
        private const val DIE_AT = "dieAt"
        private const val FOLDER = "folder"

        /** Returns when the process is dead. */
        fun publishAndDie(file: File, name: String, dieAt: Long, folder: Uri? = null) {
            val died = CountDownLatch(1)
            val connection = object : ServiceConnection {
                override fun onServiceConnected(component: ComponentName, binder: IBinder) {
                    // Android can start the service again after its death. It must not publish twice.
                    if (died.count == 0L) return
                    val message = Message.obtain().apply {
                        data.putString(FILE, file.path)
                        data.putString(NAME, name)
                        data.putLong(DIE_AT, dieAt)
                        data.putString(FOLDER, folder?.toString())
                    }
                    Messenger(binder).send(message)
                }

                override fun onServiceDisconnected(component: ComponentName) = died.countDown()
            }
            context.bindService(
                Intent(context, DyingPublisherService::class.java),
                connection,
                Context.BIND_AUTO_CREATE
            )
            try {
                assertTrue("The process did not die", died.await(60, TimeUnit.SECONDS))
            } finally {
                context.unbindService(connection)
            }
        }
    }
}
