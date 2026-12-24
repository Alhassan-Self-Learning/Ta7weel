package com.ta7weel.engine.ffmpeg

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.FileFormat
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.testing.PictureSamples
import com.ta7weel.testing.RandomInputs
import com.ta7weel.testing.RandomTexts
import com.ta7weel.testing.RandomTexts.pick
import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import kotlin.random.Random
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/** What FFprobe says comes from the file, so a file can make it say nearly anything. */
@RunWith(AndroidJUnit4::class)
class RandomFactsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val answer = """{"streams":[{"index":0,"codec_name":"mpeg2video","codec_type":"video","width":240,"height":240,
        "sample_aspect_ratio" "4:3", "pix_fmt" "yuv420p", "field_order" "tt", "r_frame_rate" "30/1", "avg_frame_rate"
        "30/1",
        "duration":"2.9","bit_rate":"900","color_transfer":"smpte2084","disposition":{"attached_pic":0},
        "side_data_list":[{"rotation":-90}]},{"index":1,"codec_name":"flac","codec_type":"audio","sample_rate":"44100",
        "channels" "bit_rate" "128000", "bits_per_raw_sample" "16", "tags" "title" "a" "index" "codec_name" "mjpeg",
        "codec_type":"video","width":64,"height":64,"disposition":{"attached_pic":1}}],
        "format":{"format_name":"mpeg","duration":"2.977578","bit_rate":"242111","tags":{"TITLE":"b","artist":"c"}}}"""
    private val strange = listOf(
        "\"0:1\"", "\"1:0\"", "\"Infinity:Infinity\"", "\"NaN\"", "\"-5\"", "\"1e300\"", "\"0/0\"", "\"N/A\"", "null",
        "{}",
        "[]", "2147483647", "-2147483648", "\"2147483647\"", "\"99999999999999999999\"", "\"\"", "true", "0",
        "\"video\""
    )

    @Test
    fun everyAnswerIsReadOrRefused() = RandomInputs.tryAll("Facts", usual = 3_000, share = 10) {
        val values = Regex(":(\"[^\"]*\"|-?[0-9]+)").findAll(answer).toList()
        val check = { random: Random ->
            var text = answer
            repeat(random.nextInt(1, 5)) { text = text.replace(random.pick(values).value, ":" + random.pick(strange)) }
            if (random.nextInt(4) == 0) text = RandomTexts.changed(text, random, 4)
            try {
                val facts = Facts.read(text)
                val recipes = Recipes(
                    CommandFile.Own(File("/staging/a")),
                    facts,
                    random.pick(listOf(FileFormat.Mp4, FileFormat.Gif, FileFormat.Mp3)),
                    ConversionOptions(maxBytes = if (random.nextBoolean()) 100_000 else null)
                )
                recipes.estimate()
            } catch (e: FileProblem) {
                assertTrue(e.message.orEmpty().isNotEmpty())
            }
            Unit
        }
        check
    }

    @Test
    fun everyTiffIsReadOrNot() {
        val samples = PictureSamples(ApplicationProvider.getApplicationContext<Context>())
        val pictures = listOf("jpeg-inside.tiff", "see-through.tiff").map(samples::bytes)
        RandomInputs.tryAll("Starts of TIFF files", usual = 1_000, share = 40) {
            val file = folder.newFile()
            val check = { random: Random ->
                file.writeBytes(RandomTexts.changed(random.pick(pictures), random, 8))
                FileChannel.open(file.toPath(), StandardOpenOption.READ).use(TiffHeader::compression)
                Unit
            }
            check
        }
    }
}
