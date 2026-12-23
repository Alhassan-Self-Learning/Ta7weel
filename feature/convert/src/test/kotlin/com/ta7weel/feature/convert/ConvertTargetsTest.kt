package com.ta7weel.feature.convert

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.model.FileFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ConvertTargetsTest {
    @Test
    fun everyFormatCanBecomeSomethingElse() = FileFormat.entries.forEach {
        val targets = targetsFor(listOf(it))
        assertTrue("$it", targets.isNotEmpty())
        assertFalse("$it to itself", it in targets)
    }

    @Test
    fun aBatchGetsOnlyWhatSuitsEveryFile() {
        assertEquals(
            listOf(FileFormat.Jpeg, FileFormat.Png, FileFormat.WebP, FileFormat.Pdf),
            targetsFor(listOf(FileFormat.Heic, FileFormat.Jpeg))
        )
        assertEquals(listOf(FileFormat.Pdf), targetsFor(listOf(FileFormat.Jpeg, FileFormat.Docx)))
        assertEquals(emptyList<FileFormat>(), targetsFor(listOf(FileFormat.Jpeg, FileFormat.Mp3)))
        assertEquals(emptyList<FileFormat>(), targetsFor(emptyList()))
    }

    @Test
    fun theChoiceIsStoredWithTheJob() {
        (Quality.entries + null).forEach {
            val options = ConversionOptions(it)
            assertEquals(options, ConversionOptions.fromJson(options.toJson()))
        }
        assertNull(ConversionOptions.fromJson("""{"counting":1}"""))
        assertNull(ConversionOptions.fromJson("not JSON"))
    }
}
