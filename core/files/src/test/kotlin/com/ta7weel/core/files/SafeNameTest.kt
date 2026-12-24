package com.ta7weel.core.files

import com.ta7weel.core.model.FileFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeNameTest {
    private fun output(original: String, preset: String? = null, format: FileFormat = FileFormat.Jpeg) =
        SafeName.forOutput(original, preset, format)

    private fun bytes(name: String) = name.encodeToByteArray().size

    @Test
    fun buildsTheNameOfTheResult() {
        assertEquals("IMG_1.jpg", output("IMG_1.heic"))
        assertEquals("Trip (WhatsApp size).mp4", output("Trip.mov", "WhatsApp size", FileFormat.Mp4))
        assertEquals("Chapter 1.5.jpg", output("Chapter 1.5"))
        assertEquals("a.b.jpg", output("a.b.PNG"))
    }

    @Test
    fun keepsArabicWithItsMarks() {
        assertEquals("محاضرة ٤ - الأحياء.mp3", output("محاضرة ٤ - الأحياء.m4a", format = FileFormat.Mp3))
        assertEquals("مُحَمَّد (جودة عالية).jpg", output("مُحَمَّد.png", "جودة عالية"))
        assertEquals("می‌خواهم.jpg", output("می‌خواهم.png"))
    }

    @Test
    fun keepsEmojiWhole() {
        assertEquals("👨‍👩‍👧 🇴🇲 trip.jpg", output("👨‍👩‍👧 🇴🇲 trip.png"))
        val family = "👨‍👩‍👧"
        val name = output(family.repeat(40) + ".png").removeSuffix(".jpg")
        assertTrue(name.isNotEmpty())
        assertEquals("An emoji was cut in half", "", name.replace(family, ""))
    }

    @Test
    fun neverLeavesTheFolder() {
        assertEquals("file.jpg", output("../../file.png"))
        assertEquals("file.jpg", output("..\\..\\file.png"))
        assertEquals("etc_passwd.jpg", output("/etc/passwd"))
        assertEquals("AC_DC.jpg", output("AC/DC.png"))
        assertEquals("Ta7weel.jpg", output("../.."))
        assertEquals("a (__b).jpg", output("a.png", ":/../b"))
        listOf("../a", "a/../../b", "..", ".", "/", "\u0000/..", "....//a").forEach {
            val name = SafeName.clean(it)
            assertFalse("$it became $name", '/' in name || '\\' in name || name.startsWith("."))
        }
    }

    @Test
    fun replacesWhatStorageCannotHold() {
        assertEquals("a_b_c_d_e_f_g.jpg", output("a:b*c?d\"e<f|g.png"))
        assertEquals("line one two.jpg", output("line\none\t\u0000 two.png"))
        assertEquals("hidden.jpg", output(".hidden.png"))
        assertEquals("dots.jpg", output("dots. . ."))
        assertEquals("Ta7weel.jpg", output("   "))
        assertEquals("half.jpg", output("half\uD83D.png"))
    }

    @Test
    fun removesInvisibleCharactersThatDisguiseAName() {
        assertEquals("photogpj.exe.jpg", output("photo\u202Egpj.exe"))
        assertEquals(output("صورة.png"), output("\u200Fصورة\u200E.png"))
    }

    @Test
    fun shortensLongNames() {
        listOf("a", "ع", "漢", "😀", "e\u0301\u0302").forEach { letter ->
            val name = output(letter.repeat(300) + ".png", "WhatsApp size")
            assertTrue("$name is too long", name.length <= SafeName.MAX_CHARACTERS)
            assertTrue("$name has ${bytes(name)} bytes", bytes(name) <= SafeName.MAX_BYTES)
            assertTrue("The end was cut: $name", name.endsWith(" (WhatsApp size).jpg"))
            assertTrue("$name is needlessly short", name.length > 60)
        }
        val longPreset = output("a".repeat(300), "ب".repeat(300))
        assertTrue(longPreset.length <= SafeName.MAX_CHARACTERS && longPreset.startsWith("aaa"))
    }

    @Test
    fun numbersNamesThatAreTaken() {
        val taken = setOf("a (x).jpg", "a (x) (1).jpg")
        assertEquals("b.jpg", SafeName.firstFree("b.jpg") { it in taken })
        assertEquals("a (x) (2).jpg", SafeName.firstFree("a (x).jpg") { it in taken })
        assertEquals("a (x) (33).jpg", SafeName.firstFree("a (x).jpg", from = 33) { it in taken })

        val longest = output("ع".repeat(300))
        val numbered = SafeName.firstFree(longest) { it == longest }
        assertTrue(numbered.endsWith(" (1).jpg") && bytes(numbered) <= SafeName.MAX_BYTES)
    }

    @Test
    fun cleansNamesForDisplay() {
        assertEquals("photo.HEIC", SafeName.clean("photo.HEIC"))
        assertEquals("Ta7weel", SafeName.clean(null))
        val long = SafeName.clean("a".repeat(300) + ".heic")
        assertTrue(long.length == SafeName.MAX_CHARACTERS && long.endsWith(".heic"))
    }

    @Test
    fun aLongEndingIsPartOfTheName() {
        val name = "a." + "b".repeat(SafeName.MAX_CHARACTERS - 2)
        val numbered = SafeName.firstFree(name) { it == name }
        assertTrue("$numbered is too long", numbered.length <= SafeName.MAX_CHARACTERS)
        assertTrue(numbered, numbered.endsWith(" (1)"))
    }

    @Test
    fun cleaningTwiceChangesNothing() {
        listOf("e\u0301.jpg", "a\u200F.b", " . a . ", "x".repeat(500)).forEach {
            assertEquals(SafeName.clean(it), SafeName.clean(SafeName.clean(it)))
        }
    }
}
