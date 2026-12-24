package com.ta7weel.engine.image

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.ta7weel.testing.PictureSamples
import com.ta7weel.testing.RandomInputs
import com.ta7weel.testing.RandomTexts
import com.ta7weel.testing.RandomTexts.pick
import java.io.IOException
import kotlin.random.Random
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Drawings with anything in them. */
@RunWith(RobolectricTestRunner::class)
class RandomDrawingsTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun everyDrawingHasAnEnd() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val drawing = PictureSamples(context).bytes("drawing.svg").decodeToString()
        val values = Regex("\"[^\"]*\"").findAll(drawing).map { it.value }.toList()
        val strange = listOf(
            "\"-1\"", "\"0\"", "\"1e39\"", "\"NaN\"", "\"100%\"", "\"0 0 0 0\"", "\"url(#a)\"", "\"#a\"", "\"M0 0z\"",
            "\"rotate(1e30)\"", "\"matrix(0 0 0 0 0 0)\"", "\"\"", "\"none\"", "\"file:///data\"", "\"#fffffffff\""
        )
        RandomInputs.tryAll("Drawings", usual = 200, share = 1_000) {
            val opener = SvgOpener(context.contentResolver)
            val input = folder.newFile()
            val output = folder.newFile()
            val check = { random: Random ->
                var text = drawing
                repeat(random.nextInt(1, 5)) { text = text.replace(random.pick(values), random.pick(values + strange)) }
                if (random.nextInt(3) == 0) text = RandomTexts.changed(text, random, 5)
                input.writeText(text)
                try {
                    runBlocking { opener.open(Uri.fromFile(input), 64, output) }
                } catch (e: IOException) {
                    assertNotNull(e)
                }
                Unit
            }
            check
        }
    }
}
