package com.ta7weel.engine.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.ConvertRequest
import com.ta7weel.engine.api.EngineEvent
import com.ta7weel.engine.api.InputRef
import com.ta7weel.engine.api.PictureOpener
import com.ta7weel.testing.NoNetworkRule
import com.ta7weel.testing.PictureSamples
import com.ta7weel.testing.assertLooksLike
import java.io.File
import java.util.zip.GZIPOutputStream
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.flow.single
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SvgOpenerTest {
    @get:Rule
    val folder = TemporaryFolder()

    @get:Rule
    val noNetwork = NoNetworkRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val samples = PictureSamples(context)
    private val opener = SvgOpener(context.contentResolver)

    private fun draw(text: String, longestSide: Int? = null): Bitmap = draw(text.encodeToByteArray(), longestSide)

    private fun draw(bytes: ByteArray, longestSide: Int? = null): Bitmap = runBlocking {
        val input = folder.newFile().apply { writeBytes(bytes) }
        val result = folder.newFile()
        opener.open(Uri.fromFile(input), longestSide, result)
        BitmapFactory.decodeFile(result.path)
    }

    private fun assertColor(expected: Int, picture: Bitmap, x: Int, y: Int) {
        val seen = picture.getPixel(x, y)
        val isRight = listOf(Color::alpha, Color::red, Color::green, Color::blue)
            .all { abs(it(expected) - it(seen)) <= 3 }
        assertTrue("${Integer.toHexString(seen)} at $x, $y", isRight)
    }

    private fun svg(attributes: String, content: String = "") =
        """<svg xmlns="http://www.w3.org/2000/svg" $attributes>$content</svg>"""

    @Test
    fun `a drawing is sharp and keeps its shape, its colours and what is empty`() {
        val picture = draw(samples.bytes("drawing.svg"), 640)
        assertEquals(640 to 480, picture.width to picture.height)
        assertColor(Color.rgb(0xF0, 0xC8, 0x46), picture, 130, 120)
        assertColor(Color.rgb(0xAA, 0x32, 0x32), picture, 170, 360)
        assertColor(Color.TRANSPARENT, picture, 560, 300)
        assertColor(Color.TRANSPARENT, picture, 560, 80)
        val packed = File(folder.root, "packed").also { file ->
            GZIPOutputStream(file.outputStream()).use { it.write(samples.bytes("drawing.svg")) }
        }
        assertTrue("The packed kind is the same", draw(packed.readBytes(), 640).sameAs(picture))
    }

    @Test
    fun `a photo inside of a drawing is drawn`() {
        val picture = draw(samples.bytes("photo.svg"))
        assertEquals(1024 to 768, picture.width to picture.height)
        assertLooksLike(samples.reference(), picture)
    }

    @Test
    fun `a small icon becomes a picture that can be used, and a huge one stays possible`() {
        val square = """<rect width="24" height="12" fill="#ff0000"/>"""
        val icon = draw(svg("""width="24" height="12"""", square))
        assertEquals(1024 to 512, icon.width to icon.height)
        assertColor(Color.RED, icon, 1020, 508)
        val onlyBox = draw(svg("""viewBox="0 0 24 12"""", square), 100)
        assertEquals(100 to 50, onlyBox.width to onlyBox.height)
        val huge = draw(svg("""width="90000" height="45000"""", square))
        assertEquals(4096 to 2048, huge.width to huge.height)
        val thin = draw(svg("""width="10000" height="1"""", square), 100)
        assertEquals(100 to 1, thin.width to thin.height)
        assertEquals("No size at all", 1024, draw(svg("", square)).width)
    }

    @Test
    fun `names inside of names do not grow, and nothing outside is read`() {
        val bomb = """<!DOCTYPE svg [<!ENTITY a "aaaaaaaaaa"><!ENTITY b "&a;&a;&a;&a;&a;">]><svg>&b;</svg>"""
        assertEquals("<svg>&b;</svg>", SvgOpener.withoutEntities(bomb))
        val file = """<!DOCTYPE svg [<!ENTITY secret SYSTEM "file:///etc/hosts">]><svg>&secret;</svg>"""
        assertEquals("<svg>&secret;</svg>", SvgOpener.withoutEntities(file))
    }

    @Test
    fun `what is no drawing is an error`() {
        for (text in listOf("", "no drawing", "<svg", "<html></html>")) {
            val problem = assertThrows(text, FileProblem::class.java) { draw(text) }
            assertEquals(text, ErrorCode.DamagedFile, problem.code)
        }
    }

    @Test
    fun `the engine for pictures does the rest`() = runBlocking {
        val reader = PictureReader(context.contentResolver)
        val converter = ImageConverter(
            reader,
            pictureWriters(),
            PictureMemory(100_000_000),
            PhoneCheck(reader, folder.root),
            listOf<PictureOpener>(opener)
        )
        assertTrue(converter.capabilities().all { FileFormat.Svg in it.sources })
        val input = InputRef(Uri.fromFile(samples.copyTo(folder.root, "drawing.svg")), FileFormat.Svg)
        val output = File(folder.newFolder("job"), "result")
        val options = ConversionOptions(longestSide = 320)
        val end = converter.convert(ConvertRequest(input, FileFormat.Jpeg, options, output)).single()
        assertEquals(EngineEvent.Output(320, 240), end)
        val picture = BitmapFactory.decodeFile(output.path)
        assertTrue("What is empty is white", Color.green(picture.getPixel(280, 150)) > 250)
        assertEquals("Nothing is left behind", listOf("result"), output.parentFile?.list()?.toList())
    }

    @Test
    fun `a drawing that repeats itself without an end is refused`() {
        val groups = (1..40).joinToString("") { number ->
            """<g id="g$number"><use href="#g${number - 1}"/><use href="#g${number - 1}"/></g>"""
        }
        val endless = svg(
            """viewBox="0 0 9 9"""",
            """<defs><rect id="g0" width="1" height="1"/>$groups</defs><use href="#g40"/>"""
        )
        val quick = SvgOpener(context.contentResolver, patience = 300.milliseconds)
        val file = File(folder.root, "endless.svg").apply { writeText(endless) }
        val problem = assertThrows(FileProblem::class.java) {
            runBlocking { quick.open(Uri.fromFile(file), null, folder.newFile()) }
        }
        assertEquals(ErrorCode.TooLarge, problem.code)
    }
}
