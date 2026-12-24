package com.ta7weel.core.files

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.model.FileFormat
import com.ta7weel.testing.RandomInputs
import com.ta7weel.testing.RandomTexts
import com.ta7weel.testing.RandomTexts.oneIn
import com.ta7weel.testing.RandomTexts.pick
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Names and files as other apps and servers could send them. */
@RunWith(AndroidJUnit4::class)
class RandomNamesTest {
    private val names = listOf(
        "../../databases/history.db", "رسالة صوتية ٢٠٢٦.opus", "photo.jpg", "Chapter 1.5", ".nomedia", "a/b\\c.mp4",
        "video‮4pm.exe", "👨‍👩‍👧‍👦.png", "report (final).DOCX", "con.txt", "a".repeat(300) + ".mp3", "ملف".repeat(90)
    )

    private fun name(random: Random) =
        if (random.oneIn(4)) RandomTexts.any(random, 80) else RandomTexts.changed(random.pick(names), random, 5)

    @Test
    fun everyNameCanBeStored() = RandomInputs.tryAll("Names", usual = 5_000, share = 4) {
        val check = { random: Random ->
            val raw = name(random)
            val clean = SafeName.clean(raw)
            assertSafe(clean)
            assertEquals("Cleaning again changes nothing", clean, SafeName.clean(clean))
            assertSafe(SafeName.forOutput(raw, name(random), random.pick(FileFormat.entries)))
            SafeName.renamed(raw, clean)?.let(::assertSafe)
            val taken = random.nextInt(12)
            var asked = 0
            assertSafe(SafeName.firstFree(clean) { asked++ < taken })
        }
        check
    }

    private fun assertSafe(name: String) {
        assertTrue(name, name.isNotBlank() && name != "." && name != "..")
        assertFalse(name, name.any { it in "\"*/:<>?\\|" || it.isISOControl() })
        assertFalse("Hidden: $name", name.startsWith("."))
        assertTrue("Too long: $name", name.length <= SafeName.MAX_CHARACTERS)
        assertTrue("Too many bytes: $name", name.encodeToByteArray().size <= SafeName.MAX_BYTES)
        // Half a character is not text, and Android's media database refuses it.
        assertEquals(name, name.encodeToByteArray().decodeToString())
    }

    @Test
    fun everyFileHasAFormatOrNone() {
        val assets = ApplicationProvider.getApplicationContext<Context>().assets
        val starts = listOf("samples", "documents", "office").flatMap { folder ->
            assets.list(folder).orEmpty().map { name ->
                assets.open("$folder/$name").use { file ->
                    ByteArray(9_000).let { it.copyOf(file.read(it).coerceAtLeast(0)) }
                }
            }
        }
        assertTrue("${starts.size}", starts.size > 60)
        RandomInputs.tryAll("Starts of files", usual = 3_000, share = 10) {
            val check = { random: Random ->
                val content = RandomTexts.changed(random.pick(starts), random, 8)
                val type = random.pick(FileFormat.entries).mimeType
                FormatDetector.detect(name(random), type.takeIf { random.nextBoolean() }) { content.inputStream() }
                Unit
            }
            check
        }
    }
}
