package com.ta7weel.engine.office

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.files.isStorageFull
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.engine.api.Capability
import com.ta7weel.engine.api.ConvertRequest
import com.ta7weel.engine.api.Converter
import com.ta7weel.engine.api.EngineEvent
import com.ta7weel.engine.api.EngineId
import com.ta7weel.engine.api.InputRef
import com.ta7weel.engine.api.MediaInfo
import com.ta7weel.engine.api.Route
import com.ta7weel.engine.office.pages.OfficeProcess
import com.ta7weel.engine.office.pages.PageMaker
import java.io.EOFException
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.zip.ZipException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn

/**
 * Takes the text out of Word, PowerPoint and OpenDocument files, and the tables out of Excel and OpenDocument ones.
 * With [pages], which is LibreOffice, all of them and the older ones become a PDF with their looks.
 */
class OfficeConverter(private val resolver: ContentResolver, private val pages: PageMaker) : Converter {
    constructor(context: Context) : this(context.contentResolver, OfficeProcess(context))

    override val id = EngineId.Office

    override suspend fun capabilities(): Set<Capability> = buildSet {
        add(Capability(id, FileFormat.Txt, texts))
        add(Capability(id, FileFormat.Html, texts))
        add(Capability(id, FileFormat.Csv, tables))
        if (pages.isAvailable) add(Capability(id, FileFormat.Pdf, texts + tables + old, Route.OwnCodec))
    }

    override suspend fun probe(input: InputRef): MediaInfo? = null

    override fun convert(request: ConvertRequest): Flow<EngineEvent> = channelFlow {
        val folder = File(request.output.parentFile, "${request.output.name}.work")
        val end = try {
            // From an attempt that ended together with the app.
            folder.deleteRecursively()
            if (!folder.isDirectory && !folder.mkdirs()) throw IOException("There is no room to work")
            Conversion(request, folder, this, checkNotNull(currentCoroutineContext()[Job])).run()
        } catch (e: CancellationException) {
            throw e
        } catch (e: FileProblem) {
            EngineEvent.Failed(e.code, e.message.orEmpty())
        } catch (e: IOException) {
            val code = when {
                e.isStorageFull() -> ErrorCode.NotEnoughSpace
                e is ZipException || e is EOFException -> ErrorCode.DamagedFile
                else -> ErrorCode.Unknown
            }
            // The words of other errors can hold the name of the file, or a piece of it.
            EngineEvent.Failed(code, e.javaClass.name)
        } catch (e: OutOfMemoryError) {
            EngineEvent.Failed(ErrorCode.TooLarge, e.javaClass.name)
        } catch (e: RuntimeException) {
            EngineEvent.Failed(ErrorCode.Unknown, e.javaClass.name)
        } finally {
            folder.deleteRecursively()
        }
        send(end)
    }.flowOn(Dispatchers.IO)

    private inner class Conversion(
        private val request: ConvertRequest,
        private val folder: File,
        private val events: ProducerScope<EngineEvent>,
        private val job: Job
    ) {
        private var percent = -1

        private fun checkStop() = job.ensureActive()

        private fun report(share: Float) {
            val now = (share * 100).toInt().coerceIn(0, 100)
            if (now > percent) {
                percent = now
                events.trySend(EngineEvent.Progress(now))
            }
        }

        suspend fun run(): EngineEvent.Output {
            val file = local(request.input.uri)
            if (request.target == FileFormat.Pdf) return drawPages(file)
            if (OldOffice.isOne(file)) {
                throw if (OldOffice.isLocked(file, ::checkStop)) {
                    locked()
                } else {
                    FileProblem(ErrorCode.UnsupportedFormat, "An old file with a new name")
                }
            }
            return OfficeArchive(file, ::checkStop).use { archive ->
                if (isLocked(archive)) throw locked()
                if (request.target == FileFormat.Csv) writeTables(archive) else writeText(archive)
            }
        }

        private suspend fun drawPages(file: File): EngineEvent.Output {
            if (!OldOffice.isOne(file)) {
                OfficeArchive(file, ::checkStop).use { archive ->
                    if (isLocked(archive)) throw locked()
                    archive.checkForOtherReader()
                }
            } else if (request.input.format !in old) {
                throw if (OldOffice.isLocked(file, ::checkStop)) {
                    locked()
                } else {
                    FileProblem(ErrorCode.UnsupportedFormat, "An old file with a new name")
                }
            }
            // LibreOffice goes by the end of the name, and puts files of its own beside the document.
            val named = File(folder, "document.${request.input.format.extension}")
            file.copyTo(named)
            val made = File(folder, "pages.pdf")
            pages.makePdf(named, made)
            made.copyTo(request.output, overwrite = true)
            return EngineEvent.Output()
        }

        private fun locked() = FileProblem(ErrorCode.PasswordNeeded, "The file is locked")

        /** OpenDocument says in its list of parts which of them are locked. */
        private fun isLocked(archive: OfficeArchive): Boolean {
            var found = false
            archive.read("META-INF/manifest.xml") { xml ->
                xml.read { entry ->
                    if (entry == "file-entry") xml.read { if (it == "encryption-data") found = true }
                }
            }
            return found
        }

        private fun writeText(archive: OfficeArchive): EngineEvent.Output {
            val writer = if (request.target ==
                FileFormat.Html
            ) {
                HtmlWriter(request.output, ::checkStop)
            } else {
                PlainWriter(request.output, ::checkStop)
            }
            writer.use {
                when (request.input.format) {
                    FileFormat.Docx -> WordReader(archive, writer::add).read(::report)
                    FileFormat.Pptx -> SlideReader(archive, ::checkStop, writer::add).read(::report)
                    FileFormat.Odt -> OdtReader(archive, writer::add).read(::report)
                    else -> throw FileProblem(ErrorCode.UnsupportedFormat, "Not a text document")
                }
            }
            if (!writer.hasText) throw nothing()
            return EngineEvent.Output()
        }

        private fun nothing() = FileProblem(ErrorCode.NoText, "The document has no text")

        private fun writeTables(archive: OfficeArchive): EngineEvent.Output {
            val sheets = Sheets()
            try {
                when (request.input.format) {
                    FileFormat.Xlsx -> XlsxReader(archive, sheets, ::checkStop).read(::report)
                    FileFormat.Ods -> OdsReader(archive, sheets, ::checkStop).read(::report)
                    else -> throw FileProblem(ErrorCode.UnsupportedFormat, "Not a table")
                }
                val found = sheets.all.filterNot { it.writer.isEmpty }
                if (found.isEmpty()) throw nothing()
                if (found.size == 1) {
                    found.single().writer.finish(request.output)
                    return EngineEvent.Output()
                }
                val parts = found.map { sheet ->
                    checkStop()
                    request.newFile().also { sheet.writer.finish(it) }
                }
                return EngineEvent.Output(parts = parts, partNames = found.map { it.name })
            } finally {
                sheets.all.forEach { it.writer.close() }
            }
        }

        private inner class Sheets : SheetTarget {
            inner class Sheet(val name: String, val writer: CsvWriter)

            val all = mutableListOf<Sheet>()

            override fun begin(name: String) {
                all += Sheet(name, CsvWriter(File(folder, "${all.size}")))
            }

            override fun row(row: Int, values: List<String>) = all.last().writer.add(row, values)
        }

        private fun local(uri: Uri): File {
            if (uri.scheme == ContentResolver.SCHEME_FILE) {
                val file = File(checkNotNull(uri.path))
                if (!file.canRead()) throw gone()
                return file
            }
            val input = try {
                resolver.openInputStream(uri)
            } catch (e: FileNotFoundException) {
                throw gone(e)
            } catch (e: SecurityException) {
                throw gone(e)
            } ?: throw gone()
            return File(folder, "input").also { file ->
                input.use { from ->
                    file.outputStream().use { to ->
                        val bytes = ByteArray(64 * 1024)
                        while (true) {
                            checkStop()
                            val read = from.read(bytes)
                            if (read < 0) break
                            to.write(bytes, 0, read)
                        }
                    }
                }
            }
        }

        private fun gone(cause: Exception? = null) =
            FileProblem(ErrorCode.InputUnreadable, "The file cannot be read any more", cause)
    }

    private companion object {
        val texts = setOf(FileFormat.Docx, FileFormat.Pptx, FileFormat.Odt)
        val tables = setOf(FileFormat.Xlsx, FileFormat.Ods)
        val old = setOf(FileFormat.Doc, FileFormat.Ppt, FileFormat.Xls)
    }
}

/** The kind of file that Office wrote until 2007. A new file with a password still lies inside of one. */
private object OldOffice {
    private val start = intArrayOf(0xD0, 0xCF, 0x11, 0xE0, 0xA1, 0xB1, 0x1A, 0xE1)
    private val lockedPart = "EncryptedPackage".toByteArray(Charsets.UTF_16LE)

    fun isOne(file: File) = file.inputStream().use { input -> start.all { input.read() == it } }

    /** The name of the part is in the list of parts, which can be anywhere in the file. */
    fun isLocked(file: File, checkStop: () -> Unit): Boolean = file.inputStream().buffered().use { input ->
        var matched = 0
        var count = 0
        while (true) {
            if (count++ and 0xFFFFF == 0) checkStop()
            val byte = input.read()
            if (byte < 0) return@use false
            // Every second byte is zero, so a match can only begin again with its first letter.
            matched = when (byte.toByte()) {
                lockedPart[matched] -> matched + 1
                lockedPart[0] -> 1
                else -> 0
            }
            if (matched == lockedPart.size) return@use true
        }
        @Suppress("UNREACHABLE_CODE")
        false
    }
}
