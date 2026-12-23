package com.ta7weel.engine.office

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.ConvertRequest
import com.ta7weel.engine.api.EngineEvent
import com.ta7weel.engine.api.InputRef
import com.ta7weel.testing.OfficeSamples
import java.io.File
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Converts every sample and compares it with an approved file, letter by letter.
 *
 * What each run makes is in `build/results`. Look at a new one, the Arabic most of all, before it takes the place of
 * the approved one in `src/test/expected`.
 */
@RunWith(RobolectricTestRunner::class)
class SamplesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val samples = OfficeSamples(context)
    private var count = 0

    private fun convert(name: String, target: FileFormat): Pair<List<EngineEvent>, File> {
        val input = InputRef(Uri.fromFile(samples.copyTo(folder.root, name)), checkNotNull(FileFormat.fromName(name)))
        val output = folder.newFile("result")
        val request = ConvertRequest(input, target, ConversionOptions(), output) { folder.newFile("part${count++}") }
        val events = runBlocking { OfficeConverter(context).convert(request).toList() }
        assertFalse("Nothing is left behind", File(folder.root, "result.work").exists())
        return events to output
    }

    private fun check(name: String, file: File) {
        val made = File("build/results", name)
        made.parentFile?.mkdirs()
        file.copyTo(made, overwrite = true)
        val approved = File("src/test/expected", name)
        assertTrue("$name has to be looked at and approved", approved.exists())
        assertEquals(name, approved.readText(), file.readText())
    }

    private fun checkText(name: String, target: FileFormat) {
        val (events, output) = convert(name, target)
        assertEquals(name, EngineEvent.Output(), events.last())
        assertTrue(name, EngineEvent.Progress(100) in events)
        check("$name.${target.extension}", output)
    }

    private fun checkTables(name: String) {
        val end = convert(name, FileFormat.Csv).first.last() as EngineEvent.Output
        // The empty and the hidden sheet are not there.
        assertEquals(listOf("المبيعات Sales", "Small"), end.partNames)
        end.parts.forEachIndexed { index, part -> check("$name.${index + 1}.csv", part) }
    }

    @Test
    fun wordToText() = checkText("report.docx", FileFormat.Txt)

    @Test
    fun wordToHtml() = checkText("report.docx", FileFormat.Html)

    @Test
    fun openDocumentToText() = checkText("report.odt", FileFormat.Txt)

    @Test
    fun openDocumentToHtml() = checkText("report.odt", FileFormat.Html)

    @Test
    fun slidesToText() = checkText("slides.pptx", FileFormat.Txt)

    @Test
    fun slidesToHtml() = checkText("slides.pptx", FileFormat.Html)

    @Test
    fun excelToCsv() = checkTables("table.xlsx")

    /** Written by a program that does not calculate, so there are no results for the formulas. */
    @Test
    fun excelWithoutResultsToCsv() = checkTables("formulas.xlsx")

    @Test
    fun openDocumentToCsv() = checkTables("table.ods")

    /** Every approved file holds what its reader found, so one look at them all is enough. */
    @Test
    fun nothingHiddenIsInAnyResult() {
        val approved = File("src/test/expected").listFiles().orEmpty()
        assertEquals(12, approved.size)
        for (file in approved) {
            val text = file.readText()
            // Deleted and hidden text, sheets, slides and boxes, comments, the notes of the speaker, and the author.
            for (secret in listOf("DELETED", "HIDDEN", "COMMENT", "NOTES", "Ta7weel samples")) {
                assertFalse("$secret in ${file.name}", secret in text)
            }
        }
    }

    @Test
    fun aDocumentWithoutTextIsNamed() {
        val (events, _) = convert("only-picture.docx", FileFormat.Txt)
        assertEquals(ErrorCode.NoText, (events.last() as EngineEvent.Failed).code)
    }

    @Test
    fun aLockedDocumentIsNamed() {
        val (events, _) = convert("locked.docx", FileFormat.Txt)
        assertEquals(ErrorCode.PasswordNeeded, (events.last() as EngineEvent.Failed).code)
    }
}
