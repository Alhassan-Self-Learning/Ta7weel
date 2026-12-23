package com.ta7weel.engine.ffmpeg

import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import android.util.Log
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFmpegKitConfig
import com.arthenica.ffmpegkit.FFprobeKit
import com.arthenica.ffmpegkit.Level
import com.arthenica.ffmpegkit.LogRedirectionStrategy
import com.arthenica.ffmpegkit.Session
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONArray
import org.json.JSONObject

/**
 * Runs FFmpeg in a process of its own. A broken file can end that process, and the app only sees that it is gone.
 *
 * Knows nothing about formats or jobs. It gets a list of words and open files, and says how far it is and how it
 * ended.
 */
class FfmpegService : Service() {
    private val sessions = ConcurrentHashMap<Int, Long>()
    private val door = Messenger(Handler(Looper.getMainLooper(), ::receive))

    override fun onCreate() {
        super.onCreate()
        FFmpegKitConfig.setLogRedirectionStrategy(LogRedirectionStrategy.NEVER_PRINT_LOGS)
        FFmpegKitConfig.setLogLevel(Level.AV_LOG_ERROR)
        // A session holds the title of the song, so none is kept longer than needed.
        FFmpegKitConfig.setSessionHistorySize(MOST_AT_ONCE)
    }

    override fun onBind(intent: Intent): IBinder = door.binder

    private fun receive(message: Message): Boolean {
        when (message.what) {
            RUN -> run(message.arg1, message.data.apply { classLoader = javaClass.classLoader }, message.replyTo)
            CANCEL -> sessions[message.arg1]?.let(FFmpegKit::cancel)
        }
        return true
    }

    private fun run(id: Int, request: Bundle, reply: Messenger) {
        val words = checkNotNull(request.getStringArray(WORDS))
        val places = checkNotNull(request.getIntArray(PLACES))
        val files = checkNotNull(filesOf(request))
        places.forEachIndexed { index, place -> words[place] = files[index].fd.toString() }
        val session = when (Tool.entries[request.getInt(TOOL)]) {
            Tool.FFmpeg -> FFmpegKit.executeWithArgumentsAsync(
                words,
                { end(id, it, files, reply) },
                {},
                { reply.tell(PROGRESS, id) { putLong(TIME, it.time.toLong()) } }
            )

            Tool.FFprobe -> FFprobeKit.getMediaInformationFromCommandArgumentsAsync(
                words,
                { end(id, it, files, reply, it.getMediaInformation()?.getAllProperties()) },
                {},
                0
            )
        }
        sessions[id] = session.getSessionId()
    }

    @Suppress("DEPRECATION")
    private fun filesOf(request: Bundle): List<ParcelFileDescriptor>? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            request.getParcelableArrayList(FILES, ParcelFileDescriptor::class.java)
        } else {
            request.getParcelableArrayList(FILES)
        }

    private fun end(
        id: Int,
        session: Session,
        files: List<ParcelFileDescriptor>,
        reply: Messenger,
        facts: JSONObject? = null
    ) {
        files.forEach { it.close() }
        val code = session.getReturnCode()?.value ?: NO_CODE
        val text = facts?.withoutLongTexts()?.toString()
            ?: if (code == 0) "" else session.getAllLogsAsString(LOG_WAIT_MS).takeLast(LONGEST_LOG)
        reply.tell(END, id) {
            putInt(CODE, code)
            putString(TEXT, text)
        }
        sessions.remove(id)
        FFmpegKitConfig.deleteSession(session.getSessionId())
    }

    private fun Messenger.tell(what: Int, id: Int, fill: Bundle.() -> Unit) = try {
        send(Message.obtain(null, what, id, 0).apply { data = Bundle().apply(fill) })
    } catch (_: RemoteException) {
        Log.i("Ta7weelFfmpeg", "The app is gone")
        Unit
    }

    /** Some songs have a whole book in their tags, and a message between processes has to stay small. */
    private fun JSONObject.withoutLongTexts(): JSONObject = apply {
        for (key in keys().asSequence().toList()) {
            when (val value = get(key)) {
                is String -> if (value.length > LONGEST_TEXT) remove(key)
                is JSONObject -> value.withoutLongTexts()
                is JSONArray -> (0 until value.length()).forEach { value.optJSONObject(it)?.withoutLongTexts() }
            }
        }
    }

    internal companion object {
        const val RUN = 1
        const val CANCEL = 2
        const val PROGRESS = 3
        const val END = 4

        const val TOOL = "tool"
        const val WORDS = "words"
        const val PLACES = "places"
        const val FILES = "files"
        const val TIME = "time"
        const val CODE = "code"
        const val TEXT = "text"

        /** FFmpeg could not even start. */
        private const val NO_CODE = -1
        private const val LONGEST_LOG = 8_000

        /** What FFmpeg says arrives from another thread. */
        private const val LOG_WAIT_MS = 500
        private const val LONGEST_TEXT = 2_000
        private const val MOST_AT_ONCE = 10
    }
}
