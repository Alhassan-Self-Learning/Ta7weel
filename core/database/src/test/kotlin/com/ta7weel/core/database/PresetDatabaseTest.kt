package com.ta7weel.core.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.model.FileFormat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PresetDatabaseTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val database = PresetDatabase.open(context)
    private val presets = database.presets()

    @After
    fun close() = database.close()

    private fun preset(id: String, builtIn: Boolean = false) =
        PresetEntity(id, name = id, targetFormat = FileFormat.Mp4, options = """{"version":1}""", builtIn = builtIn)

    private suspend fun ids() = presets.observeAll().first().map { it.id }

    @Test
    fun recentlyUsedPresetsComeFirst() = runBlocking {
        listOf("a", "b", "c").forEach { presets.save(preset(it)) }
        presets.markUsed("b", 10)
        presets.markUsed("c", 20)
        assertEquals(listOf("c", "b", "a"), ids())
    }

    @Test
    fun builtInPresetsCannotBeDeleted() = runBlocking {
        presets.save(preset("own"))
        presets.save(preset("built-in", builtIn = true))
        presets.delete("own")
        presets.delete("built-in")
        assertEquals(listOf("built-in"), ids())
    }

    /** The backup copies one file, so nothing may wait in a second one. */
    @Test
    fun everythingIsInOneFile() = runBlocking {
        presets.save(preset("a"))
        val folder = checkNotNull(context.getDatabasePath(PresetDatabase.FILE_NAME).parentFile)
        val withContent = folder.listFiles().orEmpty()
            .filter { it.name.startsWith(PresetDatabase.FILE_NAME) && it.length() > 0 && !it.name.endsWith(".lck") }
        assertEquals(listOf(PresetDatabase.FILE_NAME), withContent.map { it.name })
    }

    /** The database holds these names. Changing one here without a migration would lose the user's presets. */
    @Test
    fun storedNamesHaveNotChanged() = assertEquals(
        "Jpeg Png WebP Heic Avif Gif Bmp Tiff Svg Mp4 Mov Mkv WebM ThreeGp Avi Flv Wmv Mpeg MpegTs " +
            "Mp3 M4a Aac Opus Ogg Flac Wav Amr Wma " +
            "Pdf Txt Markdown Csv Html Docx Pptx Xlsx Odt Ods Doc Ppt Xls",
        FileFormat.entries.joinToString(" ")
    )
}
