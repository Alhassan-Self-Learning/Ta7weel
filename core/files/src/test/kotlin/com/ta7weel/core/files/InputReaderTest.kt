package com.ta7weel.core.files

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.files.SharingApp.Shared
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class InputReaderTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val app = SharingApp.install()
    private val reader = InputReader(context)
    private val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0)

    private fun file(content: ByteArray): File = temporary.newFile().apply { writeBytes(content) }

    private fun share(shared: Shared): Uri {
        app.shared["1"] = shared
        return Uri.parse("content://${SharingApp.AUTHORITY}/1")
    }

    private fun assertUnreadable(uri: Uri) {
        val problem = assertThrows(FileProblem::class.java) { runBlocking { reader.read(uri) } }
        assertEquals(ErrorCode.InputUnreadable, problem.code)
    }

    @Test
    fun readsNameSizeTypeAndContent() = runBlocking {
        val input = reader.read(share(Shared("صورة 1.png", 10, "image/png", file(png))))
        assertEquals("صورة 1.png", input.name)
        assertEquals(10L, input.size)
        assertEquals(FileFormat.Png, input.format)
        repeat(2) { assertArrayEquals(png, input.open().use { it.readBytes() }) }
    }

    @Test
    fun doesNotBelieveTheNameOrType() = runBlocking {
        val input = reader.read(share(Shared("../../databases/history.jpg", -5, "image/jpeg", file(png))))
        assertEquals("databases_history.jpg", input.name)
        assertNull(input.size)
        assertEquals(FileFormat.Png, input.format)
    }

    @Test
    fun managesWithoutANameSizeOrType() = runBlocking {
        val input = reader.read(share(Shared(null, null, null, file(png))))
        assertEquals("Ta7weel", input.name)
        assertNull(input.size)
        assertEquals(FileFormat.Png, input.format)
    }

    @Test
    fun saysSoWhenAFileIsGone() {
        assertUnreadable(share(Shared("a.png", 10, "image/png", null)))
        app.failure = SecurityException("Permission ended")
        assertUnreadable(Uri.parse("content://${SharingApp.AUTHORITY}/1"))
        app.failure = NullPointerException("The other app is broken")
        assertUnreadable(Uri.parse("content://${SharingApp.AUTHORITY}/1"))
    }

    @Test
    fun aFileCanVanishAfterItWasRead() = runBlocking {
        val shared = file(png)
        val input = reader.read(share(Shared("a.png", 10, "image/png", shared)))
        shared.delete()
        assertEquals(ErrorCode.InputUnreadable, assertThrows(FileProblem::class.java) { input.open() }.code)
    }

    @Test
    fun refusesTa7weelsOwnPrivateFiles() {
        val private = File(context.filesDir, "private.png").apply { writeBytes(png) }
        assertUnreadable(Uri.fromFile(private))
        assertUnreadable(Uri.parse(private.path))
        assertUnreadable(Uri.parse("android.resource://${context.packageName}/raw/x"))
        val own = "${context.packageName}.files"
        SharingApp.install(own).shared["1"] = Shared("a.png", 10, "image/png", private)
        assertUnreadable(Uri.parse("content://$own/1"))
        assertUnreadable(Uri.parse("content://0@$own/1"))
    }
}
