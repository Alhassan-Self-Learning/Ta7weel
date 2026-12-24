package com.ta7weel.engine.document

import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.ErrorCode
import java.nio.charset.Charset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TextFileTest {
    private val arabic = "هذا ملف نصي قصير"

    @Test
    fun arabicIsReadInEveryEncoding() {
        assertEquals(arabic, TextFile.decode(arabic.toByteArray()))
        assertEquals(arabic, TextFile.decode("\uFEFF$arabic".toByteArray()))
        assertEquals(arabic, TextFile.decode("\uFEFF$arabic".toByteArray(Charsets.UTF_16LE)))
        assertEquals(arabic, TextFile.decode("\uFEFF$arabic".toByteArray(Charsets.UTF_16BE)))
        assertEquals(arabic, TextFile.decode(arabic.toByteArray(Charset.forName("windows-1256"))))
        val iso = Charset.forName("ISO-8859-6")
        assertEquals(arabic, TextFile.decode(arabic.toByteArray(iso), iso))
    }

    @Test
    fun westernTextFromAnOldWindowsStaysWestern() {
        val text = "Le café est fermé, à bientôt"
        assertEquals(text, TextFile.decode(text.toByteArray(Charset.forName("windows-1252"))))
    }

    @Test
    fun everyKindOfLineEndIsOne() {
        assertEquals("a\nb\nc\nd", TextFile.decode("a\r\nb\rc\nd".toByteArray()))
    }

    @Test
    fun aHugeTextIsRefused() {
        val problem = assertThrows(FileProblem::class.java) { TextFile.decode(ByteArray(20_000_001)) }
        assertEquals(ErrorCode.TooLarge, problem.code)
    }

    @Test
    fun aPageNamesItsEncoding() {
        fun named(html: String) = TextFile.namedInHtml(html.toByteArray())?.name()
        assertEquals("windows-1256", named("<meta charset=windows-1256>"))
        assertEquals(
            "windows-1256",
            named("<meta http-equiv='Content-Type' content='text/html; charset=Windows-1256'>")
        )
        assertNull(named("<meta charset=\"made-up\">"))
        assertNull(named("<p>Nothing</p>"))
    }

    @Test
    fun theRulesComeBeforeEverythingInAPage() {
        for (html in listOf(
            "<!DOCTYPE html><html><head><title>x</title></head><body>y</body></html>",
            "<HTML lang=ar><HEAD ><script src=a></script></HEAD></HTML>",
            "<!-- <head> --><p>Only a paragraph",
            "<img src=a><head>",
            "text"
        )) {
            val guarded = HtmlGuard.guarded(html, "css")
            val rules = guarded.indexOf("Content-Security-Policy")
            assertTrue(html, rules >= 0)
            for (what in listOf("<title", "<script", "<p>", "<img", "<body")) {
                val at = guarded.indexOf(what, ignoreCase = true)
                assertTrue("$what in $html", at < 0 || at > rules)
            }
            // A page without its first line is laid out as if it were from 1998.
            assertEquals(html, html.startsWith("<!DOCTYPE"), guarded.startsWith("<!DOCTYPE"))
            assertFalse(html, guarded.indexOf("Security") != guarded.lastIndexOf("Security"))
        }
    }

    @Test
    fun whatAPageHidesIsNoText() {
        assertEquals(listOf("a", "b"), HtmlGuard.withoutHidden("a <style>p { x: y }</style > b").split(Regex("\\s+")))
        // Looking for every end from every start would take hours here.
        for (start in listOf("<style>", "<!--", "<script>")) {
            val many = start.repeat(200_000)
            assertEquals(many, HtmlGuard.withoutHidden(many))
        }
    }
}
