package com.ta7weel.engine.document

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.ta7weel.core.model.FileFormat
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.ConvertRequest
import com.ta7weel.engine.api.DocumentOptions
import com.ta7weel.engine.api.EngineEvent
import com.ta7weel.engine.api.InputRef
import com.ta7weel.engine.api.Passwords
import com.ta7weel.engine.document.text.DocumentFonts
import com.ta7weel.testing.DocumentSamples
import com.ta7weel.testing.PictureSamples
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import kotlinx.coroutines.flow.toList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.rules.ExternalResource

/** The real engine with Android's own PDF classes, and a folder that is empty again after each test. */
class OnDevice : ExternalResource() {
    val context: Context = ApplicationProvider.getApplicationContext()
    private val tests: Context = InstrumentationRegistry.getInstrumentation().context
    val documents = DocumentSamples(tests)
    val pictures = PictureSamples(tests)
    val passwords = Passwords()
    val folder = File(context.cacheDir, "documents")
    private val job = File(folder, "job")
    val result = File(job, "result")
    private var parts = 0

    val fonts = DocumentFonts(
        latin = { tests.assets.open("plex_sans_regular.ttf") },
        latinBold = { tests.assets.open("plex_sans_semibold.ttf") },
        arabic = { tests.assets.open("plex_sans_arabic_regular.ttf") },
        arabicBold = { tests.assets.open("plex_sans_arabic_semibold.ttf") }
    )
    val converter by lazy { DocumentConverter.create(context, fonts, passwords) }

    override fun before() {
        folder.deleteRecursively()
        assertTrue(job.mkdirs())
        converter
    }

    override fun after() {
        folder.deleteRecursively()
    }

    fun approvedPage(name: String) = tests.assets.open(name).use { BitmapFactory.decodeStream(it) }

    fun document(name: String) = documents.copyTo(folder, name)

    suspend fun convert(
        inputs: List<File>,
        target: FileFormat,
        options: DocumentOptions = DocumentOptions()
    ): EngineEvent {
        val refs = inputs.map { InputRef(Uri.fromFile(it), checkNotNull(FileFormat.fromName(it.name))) }
        val request = ConvertRequest(
            refs.first(),
            target,
            ConversionOptions(document = options),
            result,
            refs.drop(1),
            newFile = { File(job, "part-${parts++}") }
        )
        val end = converter.convert(request).toList().last()
        assertEquals("Left behind", emptyList<String>(), job.list().orEmpty().filter { it.endsWith(".work") })
        return end
    }

    fun words(pdf: File): String = PDDocument.load(pdf).use { PDFTextStripper().getText(it) }
}
