package com.ta7weel.core.files

import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.MediaKind
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction
import java.util.zip.ZipInputStream

/**
 * Finds the format of a file from its first bytes.
 *
 * The name and the type another app reports only settle what bytes cannot: which kind of text it is, which kind
 * of old Office file, and whether a Windows Media file holds video.
 */
object FormatDetector {
    private const val HEAD_BYTES = 8 * 1024

    /** An archive can claim to be endless. Office files name their parts early. */
    private const val MAX_ZIP_ENTRIES = 100
    private const val MAX_UNZIPPED_BYTES = 4L * 1024 * 1024

    /** [open] is called up to twice, and starts at the beginning each time. */
    fun detect(name: String, reportedType: String?, open: () -> InputStream): FileFormat? {
        val head = open().use { it.readUpTo(HEAD_BYTES) }
        if (head.isEmpty()) return null
        val claimed = listOfNotNull(FileFormat.fromName(name), FileFormat.fromMimeType(reportedType))
        val bytes = Bytes(head)
        return image(bytes)
            ?: isoMedia(bytes)
            ?: otherMedia(bytes, claimed)
            ?: when {
                bytes.has("PK\u0003\u0004") -> open().use(::zipped)

                // A new Office file with a password lies inside of an old one.
                bytes.has(0xD0, 0xCF, 0x11, 0xE0, 0xA1, 0xB1, 0x1A, 0xE1) ->
                    claimed.firstOrNull { it in oldOffice || it in newOffice }

                // The standard lets a PDF start a little later.
                bytes.find("%PDF-") in 0..1024 -> FileFormat.Pdf

                else -> text(head, claimed, reportedType)
            }
    }

    private val oldOffice = setOf(FileFormat.Doc, FileFormat.Ppt, FileFormat.Xls)
    private val newOffice = setOf(FileFormat.Docx, FileFormat.Pptx, FileFormat.Xlsx)
    private val plainText = setOf(FileFormat.Txt, FileFormat.Markdown, FileFormat.Csv, FileFormat.Html)

    private fun image(bytes: Bytes): FileFormat? = when {
        bytes.has(0xFF, 0xD8, 0xFF) -> FileFormat.Jpeg

        bytes.has(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) -> FileFormat.Png

        bytes.has("GIF87a") || bytes.has("GIF89a") -> FileFormat.Gif

        bytes.has("RIFF") && bytes.has("WEBP", at = 8) -> FileFormat.WebP

        bytes.has("II*\u0000") || bytes.has("MM\u0000*") -> FileFormat.Tiff

        // Two letters are not much, so the four bytes that are always zero have to be there too.
        bytes.has("BM") && bytes.has("\u0000\u0000\u0000\u0000", at = 6) -> FileFormat.Bmp

        else -> null
    }

    /** MP4 and its relatives, including HEIC and AVIF, list their "brands" at the start. */
    private fun isoMedia(bytes: Bytes): FileFormat? {
        if (!bytes.has("ftyp", at = 4)) return null
        val end = bytes.int32(0).coerceIn(16, 256)
        val brands = listOf(bytes.text(8, 4)) + (16 until end step 4).map { bytes.text(it, 4) }
        val main = brands.first()
        return when {
            main.startsWith("M4A") || main.startsWith("M4B") -> FileFormat.M4a
            main == "qt  " -> FileFormat.Mov
            main.startsWith("3g") -> FileFormat.ThreeGp
            brands.any { it == "avif" || it == "avis" } -> FileFormat.Avif
            brands.any { it in heicBrands } -> FileFormat.Heic
            else -> FileFormat.Mp4
        }
    }

    private val heicBrands = setOf("heic", "heix", "heim", "heis", "hevc", "hevx", "mif1", "msf1")

    private fun otherMedia(bytes: Bytes, claimed: List<FileFormat>): FileFormat? = when {
        bytes.has(0x1A, 0x45, 0xDF, 0xA3) -> if (bytes.find("webm") in 0..64) FileFormat.WebM else FileFormat.Mkv

        bytes.has("OggS") -> if (bytes.find("OpusHead") in 0..64) FileFormat.Opus else FileFormat.Ogg

        bytes.has("RIFF") && bytes.has("WAVE", at = 8) -> FileFormat.Wav

        bytes.has("RIFF") && bytes.has("AVI ", at = 8) -> FileFormat.Avi

        bytes.has("fLaC") -> FileFormat.Flac

        bytes.has("#!AMR") -> FileFormat.Amr

        bytes.has("FLV\u0001") -> FileFormat.Flv

        bytes.has(0x30, 0x26, 0xB2, 0x75, 0x8E, 0x66, 0xCF, 0x11) ->
            if (claimed.any { it.kind == MediaKind.Audio }) FileFormat.Wma else FileFormat.Wmv

        bytes.has(0x00, 0x00, 0x01, 0xBA) || bytes.has(0x00, 0x00, 0x01, 0xB3) -> FileFormat.Mpeg

        bytes.has(0x47) && bytes.has(0x47, at = 188) && bytes.has(0x47, at = 376) -> FileFormat.MpegTs

        // Camera files put four bytes of time in front of every packet.
        bytes.has(0x47, at = 4) && bytes.has(0x47, at = 196) && bytes.has(0x47, at = 388) -> FileFormat.MpegTs

        bytes.has("ID3") -> FileFormat.Mp3

        bytes.at(0) == 0xFF && bytes.at(1) and 0xF6 == 0xF0 -> FileFormat.Aac

        // Eleven set bits, then a layer and a bit rate that exist.
        bytes.at(0) == 0xFF && bytes.at(1) and 0xE0 == 0xE0 && bytes.at(1) and 0x06 != 0 &&
            bytes.at(2) and 0xF0 != 0xF0 && FileFormat.Mp3 in claimed -> FileFormat.Mp3

        else -> null
    }

    /** Office files are archives. The names of their parts say which program they belong to. */
    private fun zipped(stream: InputStream): FileFormat? {
        val zip = ZipInputStream(stream)
        // Some programs put the pictures of all slides first. The folder they are in then has to be enough.
        var likely: FileFormat? = null
        var unzipped = 0L
        try {
            repeat(MAX_ZIP_ENTRIES) {
                val entry = zip.nextEntry ?: return null
                when {
                    // SharePoint numbers this one.
                    entry.name.startsWith("word/document") && entry.name.endsWith(".xml") -> return FileFormat.Docx

                    entry.name == "ppt/presentation.xml" -> return FileFormat.Pptx

                    entry.name == "xl/workbook.xml" -> return FileFormat.Xlsx

                    entry.name.startsWith("word/media/") -> likely = FileFormat.Docx

                    entry.name.startsWith("ppt/media/") || entry.name.startsWith("ppt/slides/") ->
                        likely =
                            FileFormat.Pptx

                    entry.name.startsWith("xl/media/") || entry.name.startsWith("xl/worksheets/") ->
                        likely =
                            FileFormat.Xlsx

                    entry.name == "mimetype" -> return FileFormat.fromMimeType(zip.readUpTo(100).decodeToString())
                }
                val buffer = ByteArray(HEAD_BYTES)
                while (true) {
                    val read = zip.read(buffer)
                    if (read < 0) break
                    unzipped += read
                    if (unzipped > MAX_UNZIPPED_BYTES) return likely
                }
            }
            return likely
        } catch (_: IOException) {
            // A damaged archive is simply not one of these.
        } catch (_: IllegalArgumentException) {
            // Names that are not valid text.
        }
        return null
    }

    private fun text(head: ByteArray, claimed: List<FileFormat>, reportedType: String?): FileFormat? {
        val claimedText = claimed.firstOrNull { it in plainText }
        val text = decode(head)
            // Older Arabic text files are not UTF-8. They count as text when their name or type says so.
            ?: return claimedText?.takeIf { head.none(::isBinary) }
        val start = text.trimStart('\uFEFF', ' ', '\t', '\r', '\n').take(1024).lowercase()
        return when {
            start.startsWith("<svg") -> FileFormat.Svg

            "<svg" in start && (start.startsWith("<?xml") || start.startsWith("<!")) -> FileFormat.Svg

            start.startsWith("<!doctype html") || start.startsWith("<html") -> FileFormat.Html

            claimedText != null -> claimedText

            claimed.isEmpty() || reportedType?.startsWith("text/") == true -> FileFormat.Txt

            // Says it is a video but holds text. It is not what it claims, and nobody asked for text.
            else -> null
        }
    }

    /** Null when the bytes are not text in UTF-8 or marked UTF-16. */
    private fun decode(head: ByteArray): String? {
        val bytes = Bytes(head)
        if (bytes.has(0xFF, 0xFE)) return head.toString(Charsets.UTF_16LE)
        if (bytes.has(0xFE, 0xFF)) return head.toString(Charsets.UTF_16BE)
        if (head.any(::isBinary)) return null
        val decoder = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
        val characters = CharBuffer.allocate(head.size)
        // Not marked as the end of the input, so a letter cut in half by the limit is no error.
        val result = decoder.decode(ByteBuffer.wrap(head), characters, head.size < HEAD_BYTES)
        return if (result.isError) null else characters.flip().toString()
    }

    /** Control characters other than tabs, line ends and page ends do not appear in text. */
    private fun isBinary(byte: Byte) = byte in 0..8 || byte in 14..26 || byte in 28..31

    private fun InputStream.readUpTo(limit: Int): ByteArray {
        val buffer = ByteArray(limit)
        var size = 0
        try {
            while (size < limit) {
                val read = read(buffer, size, limit - size)
                if (read < 0) break
                size += read
            }
        } catch (e: IOException) {
            throw unreadable(e)
        }
        return buffer.copyOf(size)
    }

    private class Bytes(private val content: ByteArray) {
        fun at(index: Int): Int = if (index in content.indices) content[index].toInt() and 0xFF else -1

        fun has(vararg expected: Int, at: Int = 0): Boolean = expected.indices.all { at(at + it) == expected[it] }

        fun has(expected: String, at: Int = 0): Boolean = expected.indices.all { at(at + it) == expected[it].code }

        fun find(expected: String): Int = (0..content.size - expected.length).firstOrNull { has(expected, it) } ?: -1

        fun text(at: Int, length: Int): String = (at until at + length)
            .map { at(it).coerceAtLeast(0).toChar() }
            .joinToString("")

        fun int32(at: Int): Int = (0..3).fold(0) { value, index -> (value shl 8) or at(at + index).coerceAtLeast(0) }
    }
}
