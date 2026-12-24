package com.ta7weel.engine.document

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.util.Size
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.files.isStorageFull
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.MediaKind
import com.ta7weel.engine.api.InputRef
import com.ta7weel.engine.api.PageFile
import com.ta7weel.engine.api.PageViewer
import com.ta7weel.engine.api.PagesResult
import com.ta7weel.engine.document.PdfFiles.Companion.mayChange
import com.ta7weel.engine.document.PdfFiles.Companion.mayCopy
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Shows pages with Android's own renderer.
 *
 * Android opens no locked PDF. It gets a copy without the lock, in the app's private cache, for as long as somebody
 * looks at it. Create one for the whole app, because the first one clears away what a crash left behind.
 */
class PhonePageViewer(context: Context) : PageViewer {
    private val resolver = context.contentResolver
    private val folder = File(context.cacheDir, "pages")
    private val isFirst = AtomicBoolean(true)

    init {
        PDFBoxResourceLoader.init(context)
    }

    override suspend fun open(input: InputRef, password: String?): PagesResult = withContext(Dispatchers.IO) {
        if (isFirst.getAndSet(false)) folder.deleteRecursively()
        if (input.format.kind == MediaKind.Image) return@withContext PagesResult.Open(Picture(input))
        if (input.format != FileFormat.Pdf) return@withContext PagesResult.Failed(ErrorCode.UnsupportedFormat)
        val own = File(folder, UUID.randomUUID().toString())
        var opened: PagesResult? = null
        try {
            if (!own.mkdirs()) throw IOException("The cache cannot be used")
            openPdf(input, password, own).also { opened = it }
        } catch (e: CancellationException) {
            (opened as? PagesResult.Open)?.file?.close()
            opened = null
            throw e
        } catch (e: IOException) {
            when {
                e is FileProblem && e.code == ErrorCode.PasswordNeeded -> PagesResult.Locked(wrong = password != null)
                e is FileProblem -> PagesResult.Failed(e.code)
                e.isStorageFull() -> PagesResult.Failed(ErrorCode.NotEnoughSpace)
                else -> PagesResult.Failed(ErrorCode.Unknown)
            }
        } catch (_: OutOfMemoryError) {
            PagesResult.Failed(ErrorCode.TooLarge)
        } catch (_: RuntimeException) {
            // PdfBox trusts what a file says about itself. This runs beside a screen, so it would close the app.
            PagesResult.Failed(ErrorCode.DamagedFile)
        } catch (_: StackOverflowError) {
            PagesResult.Failed(ErrorCode.DamagedFile)
        } finally {
            if (opened !is PagesResult.Open) withContext(NonCancellable) { own.deleteRecursively() }
        }
    }

    private suspend fun openPdf(input: InputRef, password: String?, own: File): PagesResult {
        val context = currentCoroutineContext()
        val local = if (input.uri.scheme == ContentResolver.SCHEME_FILE) {
            File(checkNotNull(input.uri.path))
        } else {
            File(own, "copy").also { resolver.copy(input.uri, it) { context.ensureActive() } }
        }
        if (PdfFiles.isCutOff(local)) throw FileProblem(ErrorCode.DamagedFile, "The PDF has no end")
        if (!PdfFiles.mayBeProtected(local)) return PagesResult.Open(Pdf(own, PageRenderer(local), true, true))
        val files = PdfFiles(own) { context.ensureActive() }
        return files.open(LocalPdf(local, password)).use { document ->
            val permission = document.currentAccessPermission
            // PdfBox takes a wrong password for a file that opens without one. There is nothing to unlock then.
            val file = if (document.isEncrypted) File(own, "open").also { files.save(document, it) } else local
            PagesResult.Open(Pdf(own, PageRenderer(file), permission.mayChange, permission.mayCopy))
        }
    }

    private class Pdf(
        private val own: File,
        private val renderer: PageRenderer,
        override val mayChange: Boolean,
        override val mayCopy: Boolean
    ) : PageFile {
        override val pages = renderer.pages
        private val turn = Mutex()
        private val lock = Any()
        private var closed = false

        /** One page at a time, and a page that has scrolled away while it waited is not drawn at all. */
        override suspend fun picture(page: Int, width: Int): Bitmap? = turn.withLock {
            runInterruptible(Dispatchers.IO) {
                synchronized(lock) {
                    if (closed) return@synchronized null
                    try {
                        renderer.draw(page) { pageWidth, _ -> width.toFloat() / pageWidth }
                    } catch (_: IOException) {
                        null
                    } catch (_: OutOfMemoryError) {
                        null
                    }
                }
            }
        }

        override fun close() {
            synchronized(lock) {
                if (closed) return
                closed = true
                renderer.close()
                own.deleteRecursively()
            }
        }
    }

    private inner class Picture(private val input: InputRef) : PageFile {
        override val pages = 1
        override val mayChange = true
        override val mayCopy = true

        override suspend fun picture(page: Int, width: Int): Bitmap? = withContext(Dispatchers.IO) {
            try {
                PictureLoader(resolver).load(input.uri, Size(width, width * 2))
            } catch (_: IOException) {
                null
            } catch (_: OutOfMemoryError) {
                null
            }
        }

        override fun close() = Unit
    }
}
