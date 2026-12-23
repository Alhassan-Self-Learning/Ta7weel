package com.ta7weel.core.files

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.FolderProblem
import com.ta7weel.testing.StorageApp
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/** Saving to a folder the user picked. The emulator tests cover the shared folders and Android's own picker. */
@RunWith(AndroidJUnit4::class)
class PickedFolderTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val picked = PickedFolder(context.contentResolver)
    private val folder: Uri = DocumentsContract.buildTreeDocumentUri(StorageApp.AUTHORITY, StorageApp.ROOT)
    private val content = ByteArray(1_000_000) { it.toByte() }
    private lateinit var disk: File
    private lateinit var storage: StorageApp
    private lateinit var finished: File

    @Before
    fun setUp() {
        disk = temporary.newFolder("disk")
        storage = StorageApp.install(disk)
        finished = temporary.newFile("finished").apply { writeBytes(content) }
        picked.keepAccess(folder)
    }

    private fun save(name: String = "صورة.jpg", onBytes: (Long) -> Unit = {}) =
        runBlocking { picked.save(folder, finished, name, FileFormat.Jpeg, onBytes) }

    private fun files() = disk.list().orEmpty().sorted()

    private fun problemWhileSaving() = assertThrows(FolderProblemException::class.java) { save() }.problem

    @Test
    fun savesTheWholeFileUnderItsName() {
        val saved = save()
        assertEquals("صورة.jpg", saved.name)
        assertEquals(content.size.toLong(), saved.size)
        assertEquals(listOf("صورة.jpg"), files())
        assertArrayEquals(content, context.contentResolver.openInputStream(saved.uri)?.use { it.readBytes() })
    }

    @Test
    fun numbersNamesThatAreTakenWhateverTheirCase() {
        File(disk, "Photo.JPG").createNewFile()
        assertEquals("photo (1).jpg", save("photo.jpg").name)
        assertEquals("photo (2).jpg", save("photo.jpg").name)
    }

    @Test
    fun theNameAppearsOnlyWhenTheFileIsComplete() {
        val seen = mutableSetOf<String>()
        save { seen += files() }
        assertTrue("$seen", seen.isNotEmpty() && seen.all { it.startsWith(".") })
    }

    @Test
    fun aCancelledOrFailedSaveLeavesNothing() {
        assertThrows(CancellationException::class.java) { save { throw CancellationException() } }
        assertEquals(emptyList<String>(), files())
        storage.onOpen = { throw IllegalStateException("The storage app crashed") }
        assertEquals(FolderProblem.CannotWrite, problemWhileSaving())
        assertEquals(emptyList<String>(), files())
    }

    @Test
    fun storageThatCannotRenameStillWorks() {
        storage.canRename = false
        assertEquals("a.jpg", save("a.jpg").name)
        assertEquals("a (1).jpg", save("a.jpg").name)
        assertEquals(listOf("a (1).jpg", "a.jpg"), files())
    }

    @Test
    fun saysWhatIsWrongWithTheFolder() {
        assertNull(picked.findProblem(folder))
        storage.readOnly = true
        assertEquals(FolderProblem.ReadOnly, problemWhileSaving())
        storage.readOnly = false
        disk.deleteRecursively()
        assertEquals(FolderProblem.NotFound, problemWhileSaving())
        picked.releaseAccess(folder)
        assertEquals(FolderProblem.AccessLost, problemWhileSaving())
        picked.releaseAccess(folder)
    }

    @Test
    fun noticesWhenAccessIsLostDuringTheCopy() {
        val problem = assertThrows(FolderProblemException::class.java) {
            save {
                picked.releaseAccess(folder)
                throw IOException("The card was removed")
            }
        }
        assertEquals(FolderProblem.AccessLost, problem.problem)
    }

    @Test
    fun removesOnlyItsOwnUnfinishedFiles() {
        val left = "${PickedFolder.TEMPORARY_START}1${PickedFolder.TEMPORARY_END}"
        listOf(left, "photo.jpg", ".hidden", "movie.part").forEach { File(disk, it).createNewFile() }
        save("new.jpg") { picked.removeUnfinished(folder) }
        assertEquals(listOf(".hidden", "movie.part", "new.jpg", "photo.jpg"), files())
    }
}
