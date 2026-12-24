package com.ta7weel.engine.office

import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.ErrorCode
import java.io.Closeable
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile

/** Another part of the file, or an address outside of it. */
internal class Relation(val type: String, val target: String, val isOutside: Boolean)

/** How far a damaged or hostile file may go. Real documents stay far below. */
internal data class Limits(
    val parts: Int = 20_000,
    /** One part with text, once it is unpacked. */
    val textBytes: Long = 100_000_000,
    /** One table. A million rows need a few hundred megabytes. */
    val tableBytes: Long = 600_000_000,
    /** Everything that is read of one file. */
    val allBytes: Long = 1_000_000_000,
    /** How many times larger a part may become. Text and tables reach about 50, and zeros about 1000. */
    val growth: Int = 200,
    /** A short part can be all spaces, and that is no harm. */
    val growthFrom: Long = 5_000_000
)

/** The archive that every Office file is. Only the parts that are asked for are unpacked, and never onto the disk. */
internal class OfficeArchive(file: File, private val checkStop: () -> Unit, private val limits: Limits = Limits()) :
    Closeable {
    private val zip = try {
        ZipFile(file)
    } catch (e: ZipException) {
        throw FileProblem(ErrorCode.DamagedFile, "The archive cannot be opened", e)
    }
    private var unpacked = 0L

    /** Some programs write `xl\sharedstrings.xml` for `xl/sharedStrings.xml`, and Office opens their files. */
    private val otherNames by lazy { zip.entries().asSequence().associateBy { plain(it.name) } }

    init {
        if (zip.size() > limits.parts) {
            zip.close()
            throw FileProblem(ErrorCode.TooLarge, "The archive has too many parts")
        }
    }

    private fun plain(name: String) = name.replace('\\', '/').lowercase()

    private fun entry(name: String): ZipEntry? = zip.getEntry(name) ?: otherNames[plain(name)]

    operator fun contains(name: String) = entry(name) != null

    /**
     * Gives the part to [block], or returns null when there is none with this name. [onShare] hears from 0 to 1 how
     * much of it has been read.
     */
    fun <T> read(name: String, isTable: Boolean = false, onShare: (Float) -> Unit = {}, block: (XmlPart) -> T): T? {
        val entry = entry(name) ?: return null
        val most = if (isTable) limits.tableBytes else limits.textBytes
        // What the archive says about itself is not to be trusted. LimitedStream counts again.
        if (entry.size > most) throw tooLarge()
        return LimitedStream(zip.getInputStream(entry), entry, most, onShare).use { stream ->
            block(XmlPart(stream, checkStop))
        }
    }

    fun <T> require(name: String, isTable: Boolean = false, onShare: (Float) -> Unit = {}, block: (XmlPart) -> T): T {
        if (name !in this) throw FileProblem(ErrorCode.DamagedFile, "A part of the document is missing")
        return checkNotNull(read(name, isTable, onShare) { listOf(block(it)) }).single()
    }

    /** What [part] points to, by its id. An empty name means the file as a whole. */
    fun relations(part: String): Map<String, Relation> {
        val folder = part.substringBeforeLast('/', "")
        val prefix = if (folder.isEmpty()) "" else "$folder/"
        val found = mutableMapOf<String, Relation>()
        read("${prefix}_rels/${part.substringAfterLast('/')}.rels") { xml ->
            xml.read { name ->
                if (name != "Relationship") return@read
                val target = xml.attribute("Target") ?: return@read
                val isOutside = xml.attribute("TargetMode") == "External"
                found[xml.attribute("Id").orEmpty()] = Relation(
                    xml.attribute("Type").orEmpty().substringAfterLast('/'),
                    if (isOutside) target else resolve(prefix, target),
                    isOutside
                )
            }
        }
        return found
    }

    /** The part with the content itself. Nearly every program uses the same name, but it is free to choose. */
    fun mainPart(usual: String): String =
        relations("").values.find { it.type == "officeDocument" && it.target in this }?.target ?: usual

    /**
     * For a reader that unpacks the parts itself: the sizes that the archive gives, and the start of every XML part,
     * where a document type would name entities. A file that lies about its sizes only harms the process it is read in.
     */
    fun checkForOtherReader() {
        var all = 0L
        zip.entries().asSequence().forEach { entry ->
            checkStop()
            all += entry.size.coerceAtLeast(0)
            val growsTooFast = entry.size > limits.growthFrom &&
                entry.size / limits.growth > entry.compressedSize.coerceAtLeast(1)
            if (entry.size > limits.tableBytes || all > limits.allBytes || growsTooFast) throw tooLarge()
            if (entry.name.endsWith(".xml", ignoreCase = true) || entry.name.endsWith(".rels", ignoreCase = true)) {
                refuseEntities(entry)
            }
        }
    }

    private fun refuseEntities(entry: ZipEntry) {
        try {
            zip.getInputStream(entry).use { XmlPart(it, checkStop) }
        } catch (e: FileProblem) {
            // Real documents have parts with other faults that nobody misses.
            if (e.message == XmlPart.ENTITIES) throw e
        }
    }

    private fun resolve(prefix: String, target: String): String {
        val steps = mutableListOf<String>()
        (if (target.startsWith('/')) target else prefix + target).split('/').forEach { step ->
            when (step) {
                "", "." -> Unit
                ".." -> steps.removeLastOrNull()
                else -> steps += step
            }
        }
        return steps.joinToString("/")
    }

    override fun close() = zip.close()

    private fun tooLarge() = FileProblem(ErrorCode.TooLarge, "A part of the archive is too large")

    private inner class LimitedStream(
        input: InputStream,
        entry: ZipEntry,
        private val most: Long,
        private val onShare: (Float) -> Unit
    ) : FilterInputStream(input) {
        private val expected = entry.size
        private val packed = entry.compressedSize.coerceAtLeast(1)
        private var count = 0L

        override fun read(): Int = super.read().also { if (it >= 0) add(1) }

        override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
            checkStop()
            return super.read(bytes, offset, length).also { if (it > 0) add(it) }
        }

        private fun add(bytes: Int) {
            count += bytes
            unpacked += bytes
            val growsTooFast = count > limits.growthFrom && count / limits.growth > packed
            if (count > most || unpacked > limits.allBytes || growsTooFast) throw tooLarge()
            if (expected > 0) onShare((count.toFloat() / expected).coerceAtMost(1f))
        }
    }
}
