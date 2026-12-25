package com.ta7weel.source.social

import android.content.Context
import android.util.Log
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.network.WebClient
import com.ta7weel.core.network.WebProblem
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.PushbackInputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request

/** A release of yt-dlp, such as 2026.12.12. They are named after their day, so the later one is the newer one. */
internal data class YtDlpVersion(private val parts: List<Int>) : Comparable<YtDlpVersion> {
    override fun compareTo(other: YtDlpVersion): Int {
        for (place in 0 until maxOf(parts.size, other.parts.size)) {
            val difference = (parts.getOrNull(place) ?: 0).compareTo(other.parts.getOrNull(place) ?: 0)
            if (difference != 0) return difference
        }
        return 0
    }

    companion object {
        private val pattern = Regex("\\d{4}\\.\\d{1,2}\\.\\d{1,2}(\\.\\d{1,6})?")

        fun parse(text: String): YtDlpVersion? =
            if (pattern.matches(text)) YtDlpVersion(text.split('.').map(String::toInt)) else null
    }
}

/**
 * Keeps yt-dlp ready to run. One version comes with the app. The sites change more often than the app, so a newer
 * official release can take its place, and is only used after it has started once on this phone.
 */
internal class YtDlp(
    private val context: Context,
    private val web: WebClient,
    private val releases: String = RELEASES,
    /** Starts the version in a folder, and returns what it says its name is. */
    private val start: suspend (folder: File) -> String?
) {
    private val root = File(context.noBackupFilesDir, "yt-dlp")
    private val lock = Mutex()
    private val asked = File(context.noBackupFilesDir, "yt-dlp-asked")

    /** When somebody last asked for a newer version. Kept in a file, because Android ends the app all the time. */
    var lastAsked: Long
        get() = if (asked.exists()) asked.readText().toLongOrNull() ?: 0 else 0
        set(value) = asked.writeText("$value")

    private var isTidy = false

    /** The folder of the newest version that works. The first call unpacks the one of the app. */
    suspend fun folder(): File = withContext(Dispatchers.IO) { lock.withLock { File(root, newest()) } }

    suspend fun version(): String = folder().name

    private suspend fun newest(): String {
        val own = context.assets.open("$ASSETS/yt-dlp-version").use { it.readBytes().decodeToString() }
        val installed = installed()
        val best = (installed + own).maxBy { checkNotNull(YtDlpVersion.parse(it)) { "$it is no version" } }
        if (best !in installed) {
            context.assets.open("$ASSETS/yt-dlp").use { put(best, it) }
        }
        // Only before the first run. Later a download can still be using an older version.
        if (!isTidy) (root.list().orEmpty().toSet() - best).forEach { File(root, it).deleteRecursively() }
        isTidy = true
        return best
    }

    private fun installed(): List<String> = root.list().orEmpty()
        .filter { YtDlpVersion.parse(it) != null && File(File(root, it), READY).exists() }

    /** Unpacks a release beside the others. [check] says whether it may stay. */
    private suspend fun put(name: String, zip: InputStream, check: suspend (File) -> Boolean = { true }): Boolean {
        val place = File(root, "$name.new")
        place.deleteRecursively()
        unpack(zip, place)
        if (!check(place)) {
            place.deleteRecursively()
            return false
        }
        File(place, READY).createNewFile()
        val target = File(root, name)
        target.deleteRecursively()
        if (!place.renameTo(target)) throw IOException("yt-dlp could not be put in its place")
        return true
    }

    /**
     * Asks for the newest official release and takes it when it is newer. Returns whether something has changed.
     *
     * @throws WebProblem when the site of the releases does not answer.
     */
    suspend fun update(): Boolean = withContext(Dispatchers.IO) {
        lock.withLock {
            val present = newest()
            val latest = latest()
            val isNewer = checkNotNull(YtDlpVersion.parse(latest)) > checkNotNull(YtDlpVersion.parse(present))
            if (!isNewer) return@withLock false
            val sum = expectedSum(load("$releases/download/$latest/SHA2-256SUMS", MOST_SUMS).decodeToString())
            val program = load("$releases/download/$latest/yt-dlp", MOST_PROGRAM)
            if (sum == null || sum != sha256(program)) {
                throw WebProblem(ErrorCode.DamagedFile, "The new yt-dlp is not the one that was published")
            }
            val isGood = put(latest, program.inputStream()) { start(it) == latest }
            if (!isGood) Log.w(TAG, "yt-dlp $latest does not start here, so $present stays")
            isGood
        }
    }

    /** The page of the latest release leads to the one with its name. */
    private suspend fun latest(): String {
        val request = Request.Builder().url("$releases/latest").head().build()
        val name = web.open(request, allowHttp = isRehearsal) { it.request.url.pathSegments.last() }
        if (YtDlpVersion.parse(name) == null) throw WebProblem(ErrorCode.ServerProblem, "No release has a name")
        return name
    }

    private suspend fun load(address: String, most: Long): ByteArray =
        web.open(Request.Builder().url(address).build(), allowHttp = isRehearsal) { answer ->
            if (!answer.isSuccessful) throw WebProblem(ErrorCode.ServerProblem, "Answer ${answer.code}")
            val source = answer.body.source()
            // One more than allowed shows that there is more.
            source.request(most + 1)
            if (source.buffer.size > most) throw WebProblem(ErrorCode.DamagedFile, "Too large for yt-dlp")
            source.readByteArray()
        }

    /** Only a test server has an address without encryption. */
    private val isRehearsal = !releases.startsWith("https://")

    companion object {
        const val ASSETS = "downloader"
        private const val TAG = "Ta7weelYtDlp"
        private const val RELEASES = "https://github.com/yt-dlp/yt-dlp/releases"
        private const val READY = "ready"
        private const val MOST_SUMS = 100_000L
        private const val MOST_PROGRAM = 20_000_000L
        private const val MOST_UNPACKED = 100_000_000L

        /** Everything outside of these two folders only serves to start yt-dlp from a command line. */
        private val wanted = Regex("yt_dlp(_ejs)?(/[A-Za-z0-9_.-]*[A-Za-z0-9_-][A-Za-z0-9_.-]*)+")

        internal fun expectedSum(list: String): String? = list.lineSequence()
            .map { it.trim().split(Regex("\\s+\\*?")) }
            .firstOrNull { it.size == 2 && it[1] == "yt-dlp" }?.first()?.lowercase()

        internal fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

        /** The official file is a zip with one line for the shell in front. */
        internal fun unpack(zip: InputStream, folder: File) {
            var left = MOST_UNPACKED
            ZipInputStream(withoutFirstLine(zip.buffered())).use { entries ->
                generateSequence { next(entries) }.forEach { entry ->
                    if (entry.isDirectory || !wanted.matches(entry.name)) return@forEach
                    val file = File(folder, entry.name)
                    file.parentFile?.mkdirs()
                    file.outputStream().use { output ->
                        val buffer = ByteArray(BUFFER)
                        while (true) {
                            val count = entries.read(buffer)
                            if (count < 0) break
                            left -= count
                            if (left < 0) throw IOException("yt-dlp is larger than it can be")
                            output.write(buffer, 0, count)
                        }
                    }
                }
            }
            if (!File(folder, "yt_dlp/__init__.py").exists()) throw FileNotFoundException("There is no yt-dlp in it")
        }

        private const val BUFFER = 64 * 1024

        private fun next(entries: ZipInputStream): ZipEntry? = try {
            entries.nextEntry
        } catch (e: IllegalArgumentException) {
            throw IOException("A name in yt-dlp is damaged", e)
        }

        private fun withoutFirstLine(input: InputStream): InputStream {
            val start = PushbackInputStream(input, 1)
            val first = start.read()
            if (first != '#'.code) {
                if (first >= 0) start.unread(first)
                return start
            }
            do {
                val next = start.read()
            } while (next >= 0 && next != '\n'.code)
            return start
        }
    }
}
