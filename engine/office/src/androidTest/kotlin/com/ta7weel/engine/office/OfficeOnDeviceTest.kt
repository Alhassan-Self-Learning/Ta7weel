package com.ta7weel.engine.office

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.ConvertRequest
import com.ta7weel.engine.api.EngineEvent
import com.ta7weel.engine.api.InputRef
import com.ta7weel.testing.OfficeSamples
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The XML and ZIP code is a part of Android, and each version brings its own. */
@RunWith(AndroidJUnit4::class)
class OfficeOnDeviceTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val tests: Context = InstrumentationRegistry.getInstrumentation().context
    private val samples = OfficeSamples(tests)
    private val folder = File(context.cacheDir, "office")
    private val output = File(folder, "result")

    @Before
    fun prepare() {
        folder.deleteRecursively()
        folder.mkdirs()
    }

    @After
    fun clean() {
        folder.deleteRecursively()
    }

    private fun convert(input: File, target: FileFormat): EngineEvent {
        var parts = 0
        val source = InputRef(Uri.fromFile(input), checkNotNull(FileFormat.fromName(input.name)))
        val request =
            ConvertRequest(source, target, ConversionOptions(), output) { File(folder, "part${parts++}") }
        return runBlocking { OfficeConverter(context).convert(request).toList() }.last()
    }

    private fun approved(name: String) = tests.assets.open(name).use { it.readBytes().decodeToString() }

    @Test
    fun everySampleGivesTheApprovedText() {
        for (name in listOf("report.docx", "report.odt", "slides.pptx")) {
            for (target in listOf(FileFormat.Txt, FileFormat.Html)) {
                assertEquals(name, EngineEvent.Output(), convert(samples.copyTo(folder, name), target))
                assertEquals(name, approved("$name.${target.extension}"), output.readText())
            }
        }
    }

    @Test
    fun everySampleGivesTheApprovedTables() {
        for (name in listOf("table.xlsx", "formulas.xlsx", "table.ods")) {
            val end = convert(samples.copyTo(folder, name), FileFormat.Csv) as EngineEvent.Output
            assertEquals(2, end.parts.size)
            end.parts.forEachIndexed { index, part ->
                assertEquals(name, approved("$name.${index + 1}.csv"), part.readText())
            }
        }
    }

    private fun word(content: (ZipOutputStream) -> Unit) = File(folder, "made.docx").also { file ->
        ZipOutputStream(file.outputStream()).use {
            it.putNextEntry(ZipEntry("word/document.xml"))
            content(it)
        }
    }

    private fun problem(input: File) = (convert(input, FileFormat.Txt) as EngineEvent.Failed).code

    @Test
    fun hostileFilesAreRefused() {
        val space = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\""
        val secret = File(folder, "secret").apply { writeText("THE SECRET") }
        val outside = word {
            it.write(
                (
                    "<!DOCTYPE x [<!ENTITY file SYSTEM \"file://${secret.path}\">]><w:document $space><w:body><w:p>" +
                        "<w:r><w:t>&file;</w:t></w:r></w:p></w:body></w:document>"
                    ).toByteArray()
            )
        }
        assertEquals(ErrorCode.DamagedFile, problem(outside))
        assertFalse("THE SECRET" in output.readText())

        val bomb = word { zip ->
            zip.write("<w:document $space><w:body>".toByteArray())
            val spaces = ByteArray(1024 * 1024) { ' '.code.toByte() }
            repeat(60) { zip.write(spaces) }
            zip.write("</w:body></w:document>".toByteArray())
        }
        assertEquals(ErrorCode.TooLarge, problem(bomb))
        assertEquals(ErrorCode.PasswordNeeded, problem(samples.copyTo(folder, "locked.docx")))
    }
}
