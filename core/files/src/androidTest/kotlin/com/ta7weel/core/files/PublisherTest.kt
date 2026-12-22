package com.ta7weel.core.files

import android.content.ContentResolver
import android.net.Uri
import android.os.Build
import android.provider.MediaStore.MediaColumns
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.FolderProblem
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The shared folders of a real Android. Robolectric has no media provider, so only this proves them. */
@RunWith(AndroidJUnit4::class)
class PublisherTest {
    private val publisher = Publisher(context)
    private val content = ByteArray(300_000) { (it % 251).toByte() }

    @Before
    @After
    fun startClean() = folders.values.forEach(::deleteEverything)

    private fun publish(
        name: String,
        format: FileFormat,
        preset: String? = null,
        content: ByteArray = this.content,
        onBytes: (Long) -> Unit = {}
    ) = runBlocking {
        publisher.publish(FinishedFile(finishedFile(content), name, format, preset), folder = null, onBytes)
    }

    private fun column(uri: Uri, column: String): String? =
        context.contentResolver.query(uri, arrayOf(column), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }

    /** Everything Ta7weel plans to write, apart from the formats that only newer phones know. */
    private val written = listOfNotNull(
        FileFormat.Jpeg,
        FileFormat.Png,
        FileFormat.WebP,
        FileFormat.Heic,
        FileFormat.Avif.takeIf { Build.VERSION.SDK_INT >= Build.VERSION_CODES.S },
        FileFormat.Gif,
        FileFormat.Mp4,
        FileFormat.WebM,
        FileFormat.Mp3,
        FileFormat.M4a,
        FileFormat.Opus,
        FileFormat.Ogg,
        FileFormat.Flac,
        FileFormat.Wav,
        FileFormat.Pdf,
        FileFormat.Txt,
        FileFormat.Csv,
        FileFormat.Html
    )

    @Test
    fun everyFormatLandsInItsFolderWithItsNameAndType() {
        val wrong = written.mapNotNull { format ->
            // Android looks inside sound files, and calls an M4A an MP3 when it finds no sound in it.
            val content = if (format == FileFormat.M4a) recordSilence() else content
            val published = publish("ملف ${format.name}.bin", format, content = content)
            val expected = "ملف ${format.name}.bin.${format.extension}"
            val folder = folders.getValue(format.kind.name)
            val found = listOf(
                published.name,
                column(published.uri, MediaColumns.DISPLAY_NAME),
                column(published.uri, MediaColumns.RELATIVE_PATH),
                // Android has its own name for a few types, such as CSV.
                FileFormat.fromMimeType(context.contentResolver.getType(published.uri))?.mimeType
            )
            val bytes = context.contentResolver.openInputStream(published.uri)?.use { it.readBytes() }
            assertArrayEquals("$format changed", content, bytes)
            found.takeIf { it != listOf(expected, expected, folder, format.mimeType) }
        }
        assertEquals("Wrong name, folder or type", emptyList<List<String?>>(), wrong)
    }

    @Test
    fun anotherAppSeesTheFileInTheFolder() {
        publish("Trip.mov", FileFormat.Mp4, "WhatsApp size")
        assertEquals(listOf("Trip (WhatsApp size).mp4"), filesOnDisk("Movies/Ta7weel/"))
        val seen = shell("content query --uri content://media/external/video/media --projection _display_name")
        assertTrue(seen, "Trip (WhatsApp size).mp4" in seen)
    }

    @Test
    fun difficultNamesAreStored() {
        val names = mapOf(
            "محاضرة ٤ - مُقدّمة.m4a" to "محاضرة ٤ - مُقدّمة.mp3",
            "👨‍👩‍👧 trip 🇴🇲.wav" to "👨‍👩‍👧 trip 🇴🇲.mp3",
            "../../../data/evil.wav" to "data_evil.mp3",
            "a:b*c?d\"e<f|g.wav" to "a_b_c_d_e_f_g.mp3"
        )
        names.forEach { (original, expected) -> assertEquals(expected, publish(original, FileFormat.Mp3).name) }
        assertEquals(names.values.toSet(), visibleFiles("Music/Ta7weel/").keys)

        listOf("a", "ع", "漢", "😀").forEach { letter ->
            val long = SafeName.forOutput(letter.repeat(300), null, FileFormat.Mp3)
            assertEquals(long, publish(letter.repeat(300), FileFormat.Mp3).name)
            assertTrue(publish(letter.repeat(300), FileFormat.Mp3).name.endsWith(" (1).mp3"))
        }
    }

    /** Android's own numbering stops after 32. */
    @Test
    fun fortyFilesWithTheSameNameAreNumbered() {
        val names = (0 until 40).map { publish("photo.png", FileFormat.Jpeg).name }
        assertEquals(listOf("photo.jpg") + (1 until 40).map { "photo ($it).jpg" }, names)
        assertEquals(names.toSet(), visibleFiles("Pictures/Ta7weel/").keys)
    }

    @Test
    fun aCancelledSaveLeavesNothing() {
        assertThrows(CancellationException::class.java) {
            publish("a.png", FileFormat.Jpeg) { throw CancellationException("The user changed their mind") }
        }
        assertEquals(emptyMap<String, Uri>(), visibleFiles("Pictures/Ta7weel/"))
        assertEquals(emptyList<String>(), filesOnDisk("Pictures/Ta7weel/"))
    }

    @Test
    fun aMissingResultIsReported() {
        val finished = FinishedFile(File(context.cacheDir, "nothing"), "a", FileFormat.Jpeg)
        val problem = assertThrows(FileProblem::class.java) { runBlocking { publisher.publish(finished) } }
        assertEquals(ErrorCode.CannotSave, problem.code)
    }

    @Test
    fun cleaningUpLeavesFinishedFilesAndTheOneBeingWritten() {
        val first = publish("first.png", FileFormat.Jpeg)
        val second = publish("second.png", FileFormat.Jpeg) { runBlocking { publisher.removeUnfinished() } }
        assertEquals(setOf(first.name, second.name), visibleFiles("Pictures/Ta7weel/").keys)
    }

    @Test
    fun aPublishedFileCanBeReadBackAsAnInput() = runBlocking {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0)
        val published = publisher.publish(FinishedFile(finishedFile(png), "صورة", FileFormat.Png))
        val input = InputReader(context).read(published.uri)
        assertEquals("صورة.png", input.name)
        assertEquals(png.size.toLong(), input.size)
        assertEquals(FileFormat.Png, input.format)
    }

    @Test
    fun anAddressNobodyAnswersIsUnreadable() {
        val uri = Uri.Builder().scheme(ContentResolver.SCHEME_CONTENT).authority("nobody.has.this").path("1").build()
        val problem = assertThrows(FileProblem::class.java) { runBlocking { InputReader(context).read(uri) } }
        assertEquals(ErrorCode.InputUnreadable, problem.code)
    }

    @Test
    fun aFolderWithoutPermissionFallsBackToTheSharedFolder() = runBlocking {
        val folder = Uri.parse("content://com.android.externalstorage.documents/tree/primary%3ADocuments")
        assertEquals(FolderProblem.AccessLost, publisher.findProblem(folder))
        val published = publisher.publish(FinishedFile(finishedFile(content), "a.png", FileFormat.Jpeg), folder)
        assertEquals(FolderProblem.AccessLost, published.folderProblem)
        assertEquals(setOf("a.jpg"), visibleFiles("Pictures/Ta7weel/").keys)
        assertNull(publish("b.png", FileFormat.Jpeg).folderProblem)
    }

    private companion object {
        val folders = mapOf(
            "Image" to "Pictures/Ta7weel/",
            "Video" to "Movies/Ta7weel/",
            "Audio" to "Music/Ta7weel/",
            "Document" to "Download/Ta7weel/"
        )
    }
}
