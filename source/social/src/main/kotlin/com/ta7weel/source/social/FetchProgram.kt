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
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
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
                    last?.let(onEvent)
                    last = read(line) ?: last
                }
                currentCoroutineContext().ensureActive()
                // The input stays open until here, because the program ends when it is closed.
                last?.takeUnless { it.optString(EVENT) == "progress" }
                    ?: throw ProgramDied("Python ended with ${exitCode(process)}")
            } finally {
                ending.cancel()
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

    private fun read(line: String): JSONObject? = try {
        JSONObject(line)
    } catch (_: JSONException) {
        Log.w("Ta7weelFetch", "A line that is no event")
        null
    }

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
