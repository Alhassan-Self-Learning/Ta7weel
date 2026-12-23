package com.ta7weel.engine.document

import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.files.isStorageFull
import com.ta7weel.core.model.ErrorCode
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.io.RandomAccessBufferedFileInputStream
import com.tom_roush.pdfbox.io.ScratchFile
import com.tom_roush.pdfbox.pdfparser.PDFParser
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import java.io.File
import java.io.FilterOutputStream
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.util.concurrent.CancellationException

/** A PDF on the phone's own storage, and the password if it has one. */
internal class LocalPdf(val file: File, val password: String? = null)

/**
 * Opens and saves PDFs with PdfBox.
 *
 * What PdfBox cannot leave in the original goes to files in [folder], and not into memory. [checkStop] throws when
 * the work was cancelled. It is called for every piece that is read or written, because PdfBox itself never asks.
 */
internal class PdfFiles(private val folder: File, private val checkStop: () -> Unit) {
    private val onDisk get() = MemoryUsageSetting.setupTempFileOnly().setTempDir(folder)

    fun new() = PDDocument(onDisk)

    /** Throws a [FileProblem] that says whether the file is locked or damaged. */
    fun open(pdf: LocalPdf): PDDocument {
        if (isCutOff(pdf.file)) throw FileProblem(ErrorCode.DamagedFile, "The PDF has no end")
        return try {
            val source = StoppableFile(pdf.file, checkStop)
            val document = try {
                PDFParser(source, pdf.password.orEmpty(), ScratchFile(onDisk)).run {
                    parse()
                    pdDocument
                }
            } catch (e: Throwable) {
                source.close()
                throw e
            }
            document.also {
                try {
                    requirePages(it)
                } catch (e: Throwable) {
                    it.close()
                    throw e
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: InvalidPasswordException) {
            throw FileProblem(ErrorCode.PasswordNeeded, "The PDF is locked", e)
        } catch (e: LinkageError) {
            // The app comes without the library for certificates.
            throw FileProblem(ErrorCode.UnsupportedFormat, "The PDF is locked with a certificate", e)
        } catch (e: IOException) {
            throw when {
                e is FileProblem -> e
                e.isStorageFull() -> e
                else -> damaged(e)
            }
        } catch (e: RuntimeException) {
            // PdfBox trusts that a number is where a number should be, and so on.
            throw damaged(e)
        } catch (e: StackOverflowError) {
            throw damaged(e)
        }
    }

    private fun requirePages(document: PDDocument) {
        val promised = document.numberOfPages
        val found = document.pages.count()
        if (found == 0 || found < promised) {
            throw FileProblem(ErrorCode.DamagedFile, "The PDF has $found of $promised pages")
        }
    }

    /** The result has no password, also when the original had one. */
    fun save(document: PDDocument, file: File) {
        document.isAllSecurityToBeRemoved = true
        file.outputStream().buffered(BUFFER_BYTES).use { document.save(StoppableOutput(it, checkStop)) }
    }

    private fun damaged(cause: Throwable) = FileProblem(ErrorCode.DamagedFile, "The PDF cannot be read", cause)

    companion object {
        private const val BUFFER_BYTES = 64 * 1024
        private const val CHUNK = 64 * 1024

        /** The author can allow opening a PDF and forbid the rest. Whoever has the author's password may do it all. */
        val AccessPermission.mayChange get() = isOwnerPermission || canModify() || canAssembleDocument()
        val AccessPermission.mayCopy get() = isOwnerPermission || canExtractContent()

        /**
         * True when only the start of a file has arrived.
         *
         * Programs that repair PDFs show what is there and leave the rest out without a word. A whole file names the
         * place of its table of contents after its last object.
         */
        fun isCutOff(file: File): Boolean = RandomAccessFile(file, "r").use { source ->
            val end = "startxref".toByteArray()
            val part = "endobj".toByteArray()
            var top = source.length()
            while (top > 0) {
                val from = (top - CHUNK).coerceAtLeast(0)
                // A few bytes more, for a word that lies across two chunks.
                val bytes = ByteArray(minOf(source.length() - from, top - from + end.size).toInt())
                source.seek(from)
                source.readFully(bytes)
                val lastEnd = bytes.lastIndexOf(end)
                val lastPart = bytes.lastIndexOf(part)
                if (lastEnd >= 0 || lastPart >= 0) return lastPart > lastEnd
                top = from
            }
            true
        }

        /** Finds every PDF that has a password or forbids something, and now and then one that does not. */
        fun mayBeProtected(file: File): Boolean = file.inputStream().use { input ->
            val word = "/Encrypt".toByteArray()
            val bytes = ByteArray(CHUNK + word.size)
            var kept = 0
            while (true) {
                val read = input.read(bytes, kept, bytes.size - kept)
                if (read < 0) return false
                val filled = kept + read
                if (bytes.lastIndexOf(word, filled) >= 0) return true
                kept = minOf(filled, word.size - 1)
                bytes.copyInto(bytes, 0, filled - kept, filled)
            }
            @Suppress("UNREACHABLE_CODE")
            false
        }

        private fun ByteArray.lastIndexOf(word: ByteArray, end: Int = size): Int {
            for (start in end - word.size downTo 0) {
                if (this[start] == word[0] && word.indices.all { this[start + it] == word[it] }) return start
            }
            return -1
        }
    }
}

private class StoppableFile(file: File, private val checkStop: () -> Unit) :
    RandomAccessBufferedFileInputStream(file) {
    private var reads = 0

    override fun read(): Int {
        // Called for every single byte of the structure, so not each one can ask.
        if (++reads and 0xFFF == 0) checkStop()
        return super.read()
    }

    override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
        checkStop()
        return super.read(bytes, offset, length)
    }
}

private class StoppableOutput(output: OutputStream, private val checkStop: () -> Unit) : FilterOutputStream(output) {
    override fun write(bytes: ByteArray, offset: Int, length: Int) {
        checkStop()
        out.write(bytes, offset, length)
    }
}
