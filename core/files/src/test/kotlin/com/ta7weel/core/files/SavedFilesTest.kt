package com.ta7weel.core.files

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.FolderProblem
import com.ta7weel.testing.MediaStorage
import com.ta7weel.testing.StorageApp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SavedFilesTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val publisher = Publisher(context)
    private val saved = publisher.saved
    private val folder: Uri = DocumentsContract.buildTreeDocumentUri(StorageApp.AUTHORITY, StorageApp.ROOT)
    private lateinit var media: MediaStorage
    private lateinit var storage: StorageApp
    private lateinit var disk: File

    @Before
    fun setUp() {
        media = MediaStorage.install()
        disk = temporary.newFolder("disk")
        storage = StorageApp.install(disk)
        publisher.keepAccess(folder)
    }

    private fun picture(id: Long, name: String = "$id.jpg", isOwn: Boolean = true, isListed: Boolean = true): Uri {
        media.entries[id] = MediaStorage.Entry(name, temporary.newFile().apply { writeText(name) }, isOwn, isListed)
        return Uri.parse("content://media/external_primary/images/media/$id")
    }

    private fun document(name: String): Uri {
        File(disk, name).writeText(name)
        return DocumentsContract.buildDocumentUriUsingTree(folder, name)
    }

    private fun missing(vararg files: Uri) = runBlocking { saved.findMissing(files.toList()) }

    private fun rename(file: Uri, name: String) = runBlocking { saved.rename(file, name) }

    @Test
    fun findsWhatWasDeletedOrPutInTheTrash() {
        val there = picture(1)
        val trashed = picture(2, isListed = false)
        val gone = picture(3).also { media.entries.remove(3) }
        val foreign = picture(4, isOwn = false)
        assertEquals(
            mapOf(there to false, trashed to true, gone to true, foreign to false),
            missing(there, trashed, gone, foreign)
        )
    }

    /** It keeps a file in its list after another app has deleted it by its path. */
    @Test
    fun android10HasToLookAtEveryFile() {
        val there = picture(1)
        val gone = picture(2).also { media.entries.getValue(2).file.delete() }
        val resolver = context.contentResolver
        val android10 = SavedFiles(resolver, PickedFolder(resolver), Dispatchers.IO, listIsExact = false)
        assertEquals(
            mapOf(there to false, gone to true),
            runBlocking { android10.findMissing(listOf(there, gone)) }
        )
    }

    @Test
    fun saysNothingAboutWhatItCannotSee() {
        val file = picture(1)
        val document = document("a.jpg")
        media.isReady = false
        publisher.releaseAccess(folder)
        assertEquals(emptyMap<Uri, Boolean>(), missing(file, document, Uri.parse("content://media/odd")))
    }

    @Test
    fun looksIntoPickedFoldersAsWell() {
        val there = document("a.jpg")
        val gone = document("b.jpg").also { File(disk, "b.jpg").delete() }
        assertEquals(mapOf(there to false, gone to true), missing(there, gone))
        disk.deleteRecursively()
        assertEquals("The whole folder is gone", mapOf(there to true, gone to true), missing(there, gone))
    }

    @Test
    fun checksThousandsOfFiles() {
        val file = temporary.newFile()
        val files = (1L..1_200L).map {
            media.entries[it] = MediaStorage.Entry("$it.jpg", file)
            Uri.parse("content://media/external_primary/images/media/$it")
        }
        (1L..700L).forEach(media.entries::remove)
        val found = runBlocking { saved.findMissing(files) }
        assertEquals(listOf(1_200, 700), listOf(found.size, found.count { it.value }))
    }

    @Test
    fun deletesOwnFilesWithoutAnotherQuestion() {
        val files = listOf(picture(1), document("a.jpg"), picture(2).also { media.entries.remove(2) })
        val result = runBlocking { saved.delete(files) }
        assertEquals("What was gone already counts as deleted", files, result.deleted)
        assertNull(result.consent)
        assertEquals(0 to 0, media.entries.size to disk.list().orEmpty().size)
    }

    @Test
    fun aDocumentThatCannotBeDeletedIsReported() {
        val file = document("a.jpg")
        publisher.releaseAccess(folder)
        storage.onDelete = { throw SecurityException("No access") }
        val result = runBlocking { saved.delete(listOf(file)) }
        assertEquals(listOf(file) to emptyList<Uri>(), result.refused to result.deleted)
    }

    /** Taking a memory card out must not empty the library. */
    @Test
    fun aFileInAFolderThatCannotBeReachedIsNotTakenForDeleted() {
        val file = document("a.jpg")
        publisher.releaseAccess(folder)
        File(disk, "a.jpg").delete()
        val result = runBlocking { saved.delete(listOf(file)) }
        assertEquals(0 to listOf(file), result.deleted.size to result.refused)
        assertEquals(ChangeResult.Refused, rename(file, "b.jpg"))
        publisher.keepAccess(folder)
        assertEquals(listOf(file), runBlocking { saved.delete(listOf(file)) }.deleted)
    }

    @Test
    fun renamesAndNumbersNamesThatAreTaken() {
        val file = picture(1, "a.jpg")
        picture(2, "Trip.jpg")
        assertEquals(ChangeResult.Done(file, "trip (1).jpg"), rename(file, "trip.jpg"))
        assertEquals("trip (1).jpg", media.entries.getValue(1).name)
        assertEquals("Its own name is free", "trip (1).jpg", (rename(file, "trip (1).jpg") as ChangeResult.Done).name)
        assertEquals("TRIP (1).jpg", (rename(file, "TRIP (1).jpg") as ChangeResult.Done).name)
        media.entries.remove(1)
        assertEquals(ChangeResult.Gone, rename(file, "b.jpg"))
    }

    @Test
    fun aRenamedDocumentGetsANewAddress() {
        val file = document("a.jpg")
        document("b.jpg")
        val done = rename(file, "b.jpg") as ChangeResult.Done
        assertEquals("b (1).jpg", done.name)
        assertEquals(mapOf(done.uri to false), missing(done.uri))
        storage.canRename = false
        assertEquals(ChangeResult.Refused, rename(done.uri, "c.jpg"))
    }

    @Test
    fun movesAFileAndTellsTheNewPlaceBeforeTheOldOneIsGone() {
        val file = picture(1, "a.jpg")
        var stillThere = false
        val result = runBlocking {
            saved.move(file, "a.jpg", FileFormat.Jpeg.mimeType, folder) { copy ->
                stillThere = 1L in media.entries && File(disk, copy.name).readText() == "a.jpg"
            }
        }
        assertEquals("a.jpg" to false, (result as ChangeResult.Done).let { it.name to it.originalStays })
        assertEquals(true to emptySet<Long>(), stillThere to media.entries.keys)
        assertEquals(listOf("a.jpg"), disk.list().orEmpty().toList())
    }

    @Test
    fun aMoveThatFailsLeavesTheFileWhereItIs() {
        val file = picture(1, "a.jpg")
        storage.readOnly = true
        val move = suspend { saved.move(file, "a.jpg", FileFormat.Jpeg.mimeType, folder) { error("Not copied") } }
        assertEquals(ChangeResult.BadFolder(FolderProblem.ReadOnly), runBlocking { move() })
        assertEquals(setOf(1L), media.entries.keys)
        media.entries.remove(1)
        assertEquals(ChangeResult.Gone, runBlocking { move() })
    }

    @Test
    fun knowsWhichFolderAFileIsIn() {
        assertEquals(folder, SavedFiles.folderOf(document("a.jpg")))
        assertNull(SavedFiles.folderOf(picture(1)))
    }

    @Test
    fun aNewNameKeepsItsEndingAndNothingElseOfTheOldOne() {
        assertEquals("رحلة.jpg", SafeName.renamed(" رحلة ", "a.jpg"))
        assertEquals("trip.jpg", SafeName.renamed("trip.jpg", "a.jpg"))
        assertEquals("trip.jpg", SafeName.renamed("trip.png", "a.jpg"))
        assertEquals("Chapter 1.5.pdf", SafeName.renamed("Chapter 1.5", "b.pdf"))
        assertEquals(null, SafeName.renamed(" .. ", "a.jpg"))
        assertEquals("a", SafeName.baseOf("a.jpg"))
    }
}
