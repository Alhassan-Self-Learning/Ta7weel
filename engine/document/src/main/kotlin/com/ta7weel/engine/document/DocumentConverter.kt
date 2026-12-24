package com.ta7weel.engine.document

import android.content.ContentResolver
import android.content.Context
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.OperationCanceledException
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.files.isStorageFull
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.MediaKind
import com.ta7weel.engine.api.Capability
import com.ta7weel.engine.api.ConvertRequest
import com.ta7weel.engine.api.Converter
import com.ta7weel.engine.api.DocumentOptions
import com.ta7weel.engine.api.EngineEvent
import com.ta7weel.engine.api.EngineId
import com.ta7weel.engine.api.InputRef
import com.ta7weel.engine.api.MediaInfo
import com.ta7weel.engine.api.PageMargin
import com.ta7weel.engine.api.PagePick
import com.ta7weel.engine.api.Passwords
import com.ta7weel.engine.document.PdfFiles.Companion.mayCopy
import com.ta7weel.engine.document.text.DocumentFonts
import com.ta7weel.engine.document.text.PdfSheets
import com.ta7weel.engine.document.text.TextPages
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn

/** Makes PDFs out of pictures, texts and other PDFs, and pictures and text out of PDFs. */
class DocumentConverter internal constructor(
    private val resolver: ContentResolver,
    private val passwords: Passwords,
    private val tools: Tools
) : Converter {
    /** What needs a real phone. Tests on a computer bring their own. */
    internal interface Tools {
        fun canRead(picture: FileFormat): Boolean

        /** Opens a new PDF the way another app would, and counts its pages. */
        fun countPages(pdf: File): Int

        /** Returns the PDF in one or more parts. */
        fun writeText(
            text: String,
            format: FileFormat,
            options: DocumentOptions,
            newPart: () -> File,
            checkStop: () -> Unit,
            onPart: (Int, Int) -> Unit
        ): List<File>

        /** Throws an [IOException] when this phone cannot print a web page. */
        suspend fun writePage(html: String, options: DocumentOptions, output: File)
    }

    override val id = EngineId.Document

    override fun joins(target: FileFormat) = target == FileFormat.Pdf

    override suspend fun capabilities(): Set<Capability> {
        val pictures = pictureFormats.filter(tools::canRead).toSet()
        return setOf(
            Capability(id, FileFormat.Pdf, pictures + texts + FileFormat.Pdf),
            Capability(id, FileFormat.Jpeg, setOf(FileFormat.Pdf)),
            Capability(id, FileFormat.Png, setOf(FileFormat.Pdf)),
            Capability(id, FileFormat.Txt, setOf(FileFormat.Pdf))
        )
    }

    /** The size of a page says little. How many there are is found by the page viewer. */
    override suspend fun probe(input: InputRef): MediaInfo? = null

    override fun convert(request: ConvertRequest): Flow<EngineEvent> = channelFlow {
        val folder = File(request.output.parentFile, "${request.output.name}.work")
        val end = try {
            if (!folder.isDirectory && !folder.mkdirs()) throw IOException("There is no room to work")
            Conversion(request, folder, this, checkNotNull(currentCoroutineContext()[Job])).run()
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            // PdfBox hides what happened inside an error of its own.
            val inside = generateSequence<Throwable>(e) { it.cause }.take(DEEPEST_CAUSE)
            inside.filterIsInstance<CancellationException>().firstOrNull()?.let { throw it }
            val problem = inside.filterIsInstance<FileProblem>().firstOrNull()
            val code = when {
                problem != null -> problem.code
                e.isStorageFull() -> ErrorCode.NotEnoughSpace
                else -> ErrorCode.Unknown
            }
            EngineEvent.Failed(code, (problem ?: e).describe())
        } catch (e: OutOfMemoryError) {
            EngineEvent.Failed(ErrorCode.TooLarge, e.describe())
        } catch (e: StackOverflowError) {
            // Lists inside of lists, a thousand deep. No program writes that.
            EngineEvent.Failed(ErrorCode.DamagedFile, e.describe())
        } catch (e: OperationCanceledException) {
            throw CancellationException("Android stopped").apply { initCause(e) }
        } catch (e: RuntimeException) {
            EngineEvent.Failed(ErrorCode.Unknown, e.describe())
        } finally {
            // It can hold a copy of a locked file without its lock.
            folder.deleteRecursively()
        }
        send(end)
    }.flowOn(Dispatchers.IO)

    /** The words of other errors can hold the name of the file, or a piece of it. */
    private fun Throwable.describe() = if (this is FileProblem) message.orEmpty() else javaClass.name

    private inner class Conversion(
        private val request: ConvertRequest,
        private val folder: File,
        private val events: ProducerScope<EngineEvent>,
        private val job: Job
    ) {
        private val options = request.options.document
        private val files = PdfFiles(folder, ::checkStop)
        private val arranger = PageArranger(files, ::checkStop)
        private var newest = 0
        private var percent = -1

        private fun checkStop() = job.ensureActive()

        private fun report(done: Int, all: Int) {
            val now = (done * 100L / all.coerceAtLeast(1)).toInt()
            if (now != percent) {
                percent = now
                events.trySend(EngineEvent.Progress(now))
            }
        }

        private fun workFile() = File(folder, "${newest++}")

        suspend fun run(): EngineEvent.Output {
            val source = request.input.format
            val parts = when (request.target) {
                FileFormat.Pdf -> when {
                    source in texts -> writeText()
                    request.inputs.all { it.format.kind == MediaKind.Image } -> writePictures()
                    else -> arrange()
                }

                FileFormat.Txt -> {
                    PdfText(files, ::checkStop).write(localPdf(0), options.pages, request.output, ::report)
                    emptyList()
                }

                else -> drawPages()
            }
            return EngineEvent.Output(parts = parts)
        }

        private suspend fun writeText(): List<File> {
            val local = local(request.input.uri)
            if (local.length() >
                TextFile.MOST_BYTES
            ) {
                throw FileProblem(ErrorCode.TooLarge, "${local.length()} bytes of text")
            }
            val bytes = local.readBytes()
            if (request.input.format == FileFormat.Html) {
                val html = TextFile.decode(bytes, TextFile.namedInHtml(bytes))
                try {
                    tools.writePage(html, options, request.output)
                    requirePages(request.output)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    if (e.isStorageFull()) throw e
                    writeText(html, FileFormat.Html)
                }
            } else {
                writeText(TextFile.decode(bytes), request.input.format)
            }
            return emptyList()
        }

        private fun writeText(text: String, format: FileFormat) {
            val parts = tools.writeText(text, format, options, ::workFile, ::checkStop, ::report)
            if (parts.size == 1) {
                if (!parts.single().renameTo(request.output)) throw IOException("The result could not be kept")
            } else {
                arranger.join(parts.map { LocalPdf(it) }, null, request.output)
            }
            requirePages(request.output)
        }

        private fun writePictures(): List<File> {
            val pages = PicturePages(files, PictureLoader(resolver))
                .write(
                    request.inputs.map {
                        it.uri
                    },
                    options.pages,
                    options,
                    request.options.quality,
                    request.output,
                    ::report
                )
            requirePages(request.output, pages)
            return emptyList()
        }

        private fun arrange(): List<File> {
            val sources = request.inputs.indices.map {
                if (request.inputs[it].format ==
                    FileFormat.Pdf
                ) {
                    localPdf(it)
                } else {
                    picturePdf(it)
                }
            }
            val splits = options.everyPage || options.pages.orEmpty().drop(1).any { it.startsFile }
            if (!splits) {
                requirePages(request.output, arranger.join(sources, options.pages, request.output, ::report))
                return emptyList()
            }
            val (source, picks) = if (sources.size == 1) {
                val all =
                    options.pages ?: List(files.open(sources.single()).use { it.numberOfPages }) { PagePick(0, it) }
                sources.single() to all
            } else {
                val joined = workFile()
                val count = arranger.join(sources, options.pages, joined)
                LocalPdf(joined) to
                    List(count) { PagePick(0, it, startsFile = options.pages?.get(it)?.startsFile ?: false) }
            }
            val parts = mutableListOf<MutableList<PagePick>>()
            picks.forEach { pick ->
                if (parts.isEmpty() || options.everyPage || pick.startsFile) parts += mutableListOf<PagePick>()
                parts.last() += pick
            }
            return arranger.split(source, parts, request.newFile, ::report)
                .onEachIndexed { index, file -> requirePages(file, parts[index].size) }
        }

        /** A photo between PDFs becomes a page of the same kind. */
        private fun picturePdf(index: Int): LocalPdf {
            val file = workFile()
            PicturePages(files, PictureLoader(resolver))
                .write(listOf(request.inputs[index].uri), null, options, request.options.quality, file) { _, _ -> }
            return LocalPdf(file)
        }

        private fun drawPages(): List<File> {
            val source = localPdf(0)
            val open = if (PdfFiles.mayBeProtected(source.file)) unlocked(source) else source.file
            if (PdfFiles.isCutOff(open)) throw FileProblem(ErrorCode.DamagedFile, "The PDF has no end")
            return PagePictures(::checkStop).write(
                pdf = open,
                pages = options.pages,
                dotsPerInch = options.detail.dotsPerInch,
                format = request.target,
                quality = request.options.quality,
                newFile = request.newFile,
                onPage = ::report
            )
        }

        /** Android opens no locked file, so it gets a copy without the lock. That is gone when the job ends. */
        private fun unlocked(source: LocalPdf): File = files.open(source).use { document ->
            if (!document.currentAccessPermission.mayCopy) {
                throw FileProblem(ErrorCode.NotAllowed, "The author does not allow copying")
            }
            if (document.isEncrypted) workFile().also { files.save(document, it) } else source.file
        }

        private fun requirePages(pdf: File, expected: Int? = null) {
            checkStop()
            val found = tools.countPages(pdf)
            if (found == 0 || (expected != null && found != expected)) {
                throw IOException("The new PDF has $found pages instead of $expected")
            }
        }

        private fun localPdf(index: Int): LocalPdf {
            val key = options.passwordKeys.getOrNull(index)
            return LocalPdf(local(request.inputs[index].uri), key?.let(passwords::find))
        }

        private fun local(uri: Uri): File {
            if (uri.scheme == ContentResolver.SCHEME_FILE) {
                val file = File(checkNotNull(uri.path))
                if (!file.canRead()) throw FileProblem(ErrorCode.InputUnreadable, "The file is gone")
                return file
            }
            return workFile().also { resolver.copy(uri, it, ::checkStop) }
        }
    }

    companion object {
        private const val DEEPEST_CAUSE = 10
        private val texts = setOf(FileFormat.Txt, FileFormat.Markdown, FileFormat.Csv, FileFormat.Html)
        private val pictureFormats = FileFormat.entries.filter { it.kind == MediaKind.Image }

        fun create(context: Context, fonts: DocumentFonts, passwords: Passwords): DocumentConverter {
            PDFBoxResourceLoader.init(context)
            return DocumentConverter(context.contentResolver, passwords, PhoneTools(context, fonts))
        }
    }
}

internal fun ContentResolver.copy(uri: Uri, file: File, checkStop: () -> Unit) {
    val input = try {
        openInputStream(uri)
    } catch (e: FileNotFoundException) {
        throw FileProblem(ErrorCode.InputUnreadable, "The file is gone", e)
    } catch (e: SecurityException) {
        throw FileProblem(ErrorCode.InputUnreadable, "The file may not be read any more", e)
    } ?: throw FileProblem(ErrorCode.InputUnreadable, "The file is gone")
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

private class PhoneTools(private val context: Context, private val fonts: DocumentFonts) : DocumentConverter.Tools {
    override fun canRead(picture: FileFormat) = ImageDecoder.isMimeTypeSupported(picture.mimeType)

    override fun countPages(pdf: File) = PageRenderer(pdf).use { it.pages }

    override fun writeText(
        text: String,
        format: FileFormat,
        options: DocumentOptions,
        newPart: () -> File,
        checkStop: () -> Unit,
        onPart: (Int, Int) -> Unit
    ): List<File> {
        val pages = TextPages(fonts, checkStop)
        var sheets: PdfSheets? = null
        fun newSheets(lying: Boolean): PdfSheets {
            val (width, height) = options.paper.run { if (lying) height to width else width to height }
            return PdfSheets(width, height, newPart).also { sheets = it }
        }
        try {
            if (format == FileFormat.Html) {
                pages.write(HtmlGuard.textOf(text), options.textMargin, newSheets(false))
            } else {
                pages.write(text, format, options.textMargin, ::newSheets, onPart)
            }
            return checkNotNull(sheets).complete()
        } finally {
            sheets?.close()
        }
    }

    override suspend fun writePage(html: String, options: DocumentOptions, output: File) =
        HtmlPages(context, fonts).write(html, options.paper, options.textMargin, output)

    private val DocumentOptions.textMargin get() = (margin ?: PageMargin.Wide).points
}
