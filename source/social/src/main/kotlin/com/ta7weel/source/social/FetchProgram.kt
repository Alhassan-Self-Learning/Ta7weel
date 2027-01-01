package com.ta7weel.source.social

import android.content.Context
import android.util.Log
import com.ta7weel.core.network.WebTunnel
import java.io.File
import java.io.IOException
import java.security.KeyStore
import java.security.cert.Certificate
import java.util.Base64
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

/** Runs `fetch.py`, which uses yt-dlp. Every run is a process of its own, and only reaches the internet through us. */
internal interface FetchProgram {
    /** There is a Python for phones with 64 bits only. */
    val isHere: Boolean get() = true

    /**
     * Gives [order] to the program, with the yt-dlp in [ytDlp]. [onEvent] hears everything but the last event, which is
     * returned. When this is cancelled, the process is ended.
     */
    suspend fun run(order: JSONObject, ytDlp: File, onEvent: (JSONObject) -> Unit = {}): JSONObject
}

/** The program ended without an answer. */
internal class ProgramDied(message: String) : IOException(message)

internal class PythonProgram(
    private val context: Context,
    /** The only way to the internet, new for each run. */
    private val openDoor: () -> WebTunnel,
    private val certificatesOfPhone: () -> ByteArray = ::systemCertificates
) : FetchProgram {
    /** Android puts the files of the package `python` here, and lets nobody change them. */
    private val programs by lazy { File(context.applicationInfo.nativeLibraryDir.orEmpty()) }
    override val isHere by lazy { File(programs, PYTHON).exists() }
    private val home = File(context.cacheDir, "downloader")
    private val script by lazy {
        // Python wants a file. It is written again after each update of the app.
        File(home, "fetch.py").also { file ->
            context.assets.open("${YtDlp.ASSETS}/fetch.py").use { file.replaceWith(it.readBytes()) }
        }
    }
    private val certificates by lazy { File(home, "certificates.pem").also { it.replaceWith(certificatesOfPhone()) } }

    override suspend fun run(order: JSONObject, ytDlp: File, onEvent: (JSONObject) -> Unit): JSONObject =
        withContext(Dispatchers.IO) {
            File(home, "cache").mkdirs()
            openDoor().use { door ->
                val complete = JSONObject(order.toString())
                    .put("ytdlp", ytDlp.path)
                    .put("cache", File(home, "cache").path)
                    .put("quickjs", File(programs, "libqjs.so").path)
                    .put("proxy", door.address)
                    .put("proxy6", door.addressOfIpv6)
                talk(start(), complete, onEvent)
            }
        }

    private fun start(): Process {
        val builder = ProcessBuilder(File(programs, PYTHON).path, script.path)
            .directory(home)
            // Errors come as events. The rest is of no use on a phone, and could name what the user looks at.
            .redirectError(File("/dev/null"))
        builder.environment().apply {
            put("LD_LIBRARY_PATH", programs.path)
            put("HOME", home.path)
            put("TMPDIR", home.path)
            put("SSL_CERT_FILE", certificates.path)
        }
        return builder.start()
    }

    private suspend fun talk(process: Process, order: JSONObject, onEvent: (JSONObject) -> Unit): JSONObject =
        coroutineScope {
            val ending = launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    awaitCancellation()
                } finally {
                    process.destroyForcibly()
                }
            }
            // Counted and not measured. Android can freeze both programs for a while, and that is nobody's silence.
            val silentChecks = AtomicInteger()
            // Every wait of the program has a limit of its own. This is for whatever nobody thought of.
            val watching = launch {
                while (silentChecks.incrementAndGet() < MOST_SILENT_CHECKS) delay(CHECK_EVERY)
                Log.w("Ta7weelFetch", "The program says nothing any more")
                process.destroyForcibly()
            }
            try {
                val input = process.outputStream
                val output = process.inputStream.bufferedReader()
                hearing {
                    input.write("$order\n".toByteArray())
                    input.flush()
                }
                var last: JSONObject? = null
                while (true) {
                    val line = hearing { output.readLine() } ?: break
                    silentChecks.set(0)
                    val event = eventIn(line)
                    if (event == null || event.optString(EVENT) == "alive") continue
                    last?.let(onEvent)
                    last = event
                }
                currentCoroutineContext().ensureActive()
                // The input stays open until here, because the program ends when it is closed.
                last?.takeUnless { it.optString(EVENT) == "progress" }
                    ?: throw ProgramDied("Python ended with ${exitCode(process)}")
            } finally {
                ending.cancel()
                watching.cancel()
                process.destroyForcibly()
            }
        }

    /** Ending the process breaks its connection, which is no fault when that was wanted. */
    private suspend fun <T> hearing(talk: () -> T): T = try {
        talk()
    } catch (e: IOException) {
        currentCoroutineContext().ensureActive()
        throw ProgramDied("Python hung up: ${e.message}")
    }

    private fun exitCode(process: Process): String =
        if (process.waitFor(EXIT_SECONDS, TimeUnit.SECONDS)) "${process.exitValue()}" else "no end"

    /** Two runs can want the same file at the same time, and none may see half of it. */
    private fun File.replaceWith(bytes: ByteArray) {
        parentFile?.mkdirs()
        val fresh = File.createTempFile(name, null, parentFile)
        fresh.writeBytes(bytes)
        if (!fresh.renameTo(this)) throw IOException("$name could not be written")
    }

    companion object {
        const val EVENT = "event"
        private const val PYTHON = "libpythonrun.so"
        private const val EXIT_SECONDS = 2L

        private val CHECK_EVERY = 5.seconds

        /** Four minutes. The riddle of YouTube is the longest time without a word, about a minute on a slow phone. */
        private const val MOST_SILENT_CHECKS = 48
    }
}

private const val PEM_LINE = 64

/** What this phone trusts, without what somebody has added to it. */
private fun systemCertificates(): ByteArray {
    val store = KeyStore.getInstance("AndroidCAStore").apply { load(null) }
    val lines = Base64.getMimeEncoder(PEM_LINE, "\n".toByteArray())
    return store.aliases().asSequence()
        .filter { it.startsWith("system:") }
        .mapNotNull<String, Certificate>(store::getCertificate)
        .joinToString("") {
            "-----BEGIN CERTIFICATE-----\n${lines.encodeToString(it.encoded)}\n-----END CERTIFICATE-----\n"
        }
        .toByteArray()
}

/** The deepest list or object in an event is the fourth. Android's reader needs more memory for each one. */
private const val MOST_LEVELS = 20

/** Null for a line that is no event. */
internal fun eventIn(line: String): JSONObject? = try {
    if (levels(line) > MOST_LEVELS) null else JSONObject(line)
} catch (_: JSONException) {
    null
}.also { if (it == null) Log.w("Ta7weelFetch", "A line that is no event") }

private fun levels(json: String): Int {
    var now = 0
    var most = 0
    var isText = false
    var isEscaped = false
    for (sign in json) {
        when {
            isEscaped -> isEscaped = false
            sign == '\\' -> isEscaped = isText
            sign == '"' -> isText = !isText
            isText -> Unit
            sign == '{' || sign == '[' -> most = maxOf(most, ++now)
            sign == '}' || sign == ']' -> now--
        }
    }
    return most
}
