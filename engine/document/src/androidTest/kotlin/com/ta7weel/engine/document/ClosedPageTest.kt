package com.ta7weel.engine.document

import android.graphics.Bitmap
import android.graphics.Color
import android.util.Base64
import android.webkit.WebView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.model.FileFormat
import com.ta7weel.engine.api.EngineEvent
import com.ta7weel.engine.api.Paper
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A saved web page gets nothing but its own text.
 *
 * Everything the page wants would turn a part of it red. A green picture inside the page shows that pictures do
 * arrive and that colours are found.
 */
@RunWith(AndroidJUnit4::class)
class ClosedPageTest {
    @get:Rule
    val phone = OnDevice()

    private lateinit var server: ServerSocket
    private lateinit var secret: File
    private val asked = CopyOnWriteArrayList<String>()

    private fun square(color: Int) = ByteArrayOutputStream().also {
        val picture = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        picture.compress(Bitmap.CompressFormat.PNG, 100, it)
    }.toByteArray()

    @Before
    fun start() {
        secret = File(phone.folder, "secret.png").apply { writeBytes(square(Color.RED)) }
        server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (true) {
                val visitor = try {
                    server.accept()
                } catch (_: Exception) {
                    break
                }
                visitor.use {
                    asked += it.getInputStream().bufferedReader().readLine().orEmpty()
                    val picture = square(Color.RED)
                    val head = "HTTP/1.1 200 OK\r\nContent-Type: image/png\r\nContent-Length: ${picture.size}\r\n" +
                        "Connection: close\r\n\r\n"
                    it.getOutputStream().write(head.toByteArray() + picture)
                }
            }
        }
    }

    @After
    fun stop() = server.close()

    private val address get() = "http://127.0.0.1:${server.localPort}"

    private fun page(): String {
        val inside = Base64.encodeToString(square(Color.GREEN), Base64.NO_WRAP)
        val local = "file://${secret.path}"
        return """
            <!DOCTYPE html><html><head><meta charset="utf-8"><title>Trap</title>
            <link rel="stylesheet" href="$address/style.css">
            <style>@import url("$address/more.css"); body { background-image: url("$address/back.png") }</style>
            <script src="$address/script.js"></script></head>
            <body onload="document.body.style.background = 'red'">
            <p>The text of the page</p>
            <img src="data:image/png;base64,$inside" width="200" height="200">
            <img src="$address/remote.png" width="200" height="200">
            <img src="$local" width="200" height="200">
            <iframe src="$local" width="200" height="100"></iframe>
            <iframe src="$address/frame.html" width="200" height="100"></iframe>
            <p id="target">Untouched</p>
            <script>
                document.getElementById('target').textContent = 'A script was here';
                document.body.style.backgroundColor = 'red';
                new Image().src = '$address/from-script.png';
            </script>
            </body></html>
        """.trimIndent()
    }

    private fun assertClosed(pdf: File) {
        val pictures = PageRenderer(pdf).use { pages -> List(pages.pages) { pages.draw(it) { _, _ -> 1f } } }
        val colors = pictures.flatMap { picture ->
            IntArray(picture.width * picture.height).also {
                picture.getPixels(it, 0, picture.width, 0, 0, picture.width, picture.height)
            }.toList()
        }
        assertTrue("The picture inside the page is missing", colors.count { it.isMostly(Color::green) } > 5_000)
        assertEquals("Something red was loaded", 0, colors.count { it.isMostly(Color::red) })
        assertEquals("The server was asked", emptyList<String>(), asked.toList())
        val text = phone.words(pdf)
        assertTrue(text, "The text of the page" in text)
        assertTrue(text, "Untouched" in text)
        assertFalse(text, "A script was here" in text)
    }

    private fun Int.isMostly(channel: (Int) -> Int): Boolean {
        val channels = listOf(Color.red(this), Color.green(this), Color.blue(this))
        return channel(this) > 150 && channels.sum() - channel(this) < 120
    }

    @Test
    fun aScriptARemotePictureAndALocalFileAreNotLoaded() = runBlocking {
        val file = File(phone.folder, "trap.html").apply { writeText(page()) }
        assertEquals(EngineEvent.Output(), phone.convert(listOf(file), FileFormat.Pdf))
        assertClosed(phone.result)
    }

    /** The page has a second lock written into it. The first one must hold alone. */
    @Test
    fun theWebViewRefusesThemWithoutTheRulesInThePage() = runBlocking {
        val pages = HtmlPages(phone.context, phone.fonts, guard = { html, _ -> html })
        pages.write(page(), Paper.A4, 36, phone.result)
        assertClosed(phone.result)
        assertTrue("${pages.refused}", "$address/remote.png" in pages.refused)
    }

    /** Without this the server could be one that nobody can reach. */
    @Test
    fun theServerWorksForSomeoneWhoMayAsk() {
        val connection = URL("$address/check.png").openConnection() as HttpURLConnection
        assertEquals(200, connection.responseCode)
        assertEquals(listOf("GET /check.png HTTP/1.1"), asked.toList())
    }

    @Test
    fun aPageKeepsItsLooksAndItsArabic() = runBlocking {
        assertNotNull("This Android has no WebView", WebView.getCurrentWebViewPackage())
        val pages = HtmlPages(phone.context, phone.fonts)
        pages.write(phone.documents.text("page.html"), Paper.A4, 54, phone.result)
        val text = phone.words(phone.result)
        assertTrue(text, "A last line in English." in text)
        val page = PageRenderer(phone.result).use {
            assertEquals(1, it.pages)
            it.draw(0) { _, _ -> 2f }
        }
        val pixels = IntArray(page.width * page.height)
        page.getPixels(pixels, 0, page.width, 0, 0, page.width, page.height)
        // The heading has the colour that only the page's own style gives it.
        val heading = pixels.count { Color.green(it) - Color.red(it) > 60 && Color.green(it) < 140 }
        assertTrue("$heading pixels of the heading", heading > 300)
    }
}
