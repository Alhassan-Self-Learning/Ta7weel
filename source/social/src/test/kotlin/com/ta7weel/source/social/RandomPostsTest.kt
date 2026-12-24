package com.ta7weel.source.social

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.network.WebClient
import com.ta7weel.core.network.WebProblem
import com.ta7weel.source.api.Link
import com.ta7weel.testing.RandomInputs
import com.ta7weel.testing.RandomTexts
import com.ta7weel.testing.RandomTexts.oneIn
import com.ta7weel.testing.RandomTexts.pick
import java.io.File
import java.io.IOException
import java.net.UnknownHostException
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The titles and names in an answer were written by anyone, and yt-dlp can change what it says about the rest. */
@RunWith(AndroidJUnit4::class)
class RandomPostsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val link = checkNotNull(Link.parse("https://www.youtube.com/watch?v=jNQXAC9IVRw"))
    private val honest = """{"event":"found","title":"Title","author":"a","licence":null,"more":false,"items":[
        {"place":0,"thumbnail":"https://i.ytimg.com/a.jpg","seconds":19,"photo":null,"sound":{"size":300},
        "versions":[{"lines":1080,"size":5000},{"lines":240,"size":null}]},
        {"place":1,"thumbnail":null,"seconds":null,"photo":"jpg","sound":null,"versions":[]}]}"""

    @Test
    fun everyAnswerHasAnEnd() = RandomInputs.tryAll("Answers about posts", usual = 2_000, share = 10) {
        var answer = JSONObject()
        val program = object : FetchProgram {
            override suspend fun run(order: JSONObject, ytDlp: File, onEvent: (JSONObject) -> Unit) = answer
        }
        val offline = WebClient(guard = { null }, version = "1", lookUp = { throw UnknownHostException(it) })
        val downloads = SocialDownloads(
            program,
            YtDlp(context, offline) { null },
            mayUpdate = { false },
            CoroutineScope(Dispatchers.Unconfined)
        )
        val source = downloads.sources.first()
        val check = { random: Random ->
            val changed = if (random.oneIn(2)) {
                honest.replace("Title", RandomTexts.any(random, 20).let(JSONObject::quote).trim('"'))
            } else {
                RandomTexts.changed(honest, random, 4)
            }
            try {
                answer = JSONObject(if (random.oneIn(5)) changed.replace("0", random.pick(numbers)) else changed)
                runBlocking { source.resolve(link) }
            } catch (_: JSONException) {
                // The program that starts Python drops a line like this.
            } catch (e: WebProblem) {
                assertTrue(e.message.orEmpty().isNotEmpty())
            }
            Unit
        }
        check
    }

    @Test
    fun everyZipHasAnEnd() {
        val honest = context.assets.open("downloader/yt-dlp").use { it.readBytes() }.copyOf(60_000)
        RandomInputs.tryAll("Copies of yt-dlp", usual = 200, share = 1_000) {
            val folder = File.createTempFile("yt-dlp", null, context.cacheDir).apply { delete() }
            val check = { random: Random ->
                try {
                    YtDlp.unpack(RandomTexts.changed(honest, random, 6).inputStream(), folder)
                } catch (_: IOException) {
                    // It is thrown away.
                }
                Unit
            }
            check
        }
        val outside = context.cacheDir.walk().filter { it.isFile && "/yt_dlp" !in it.path }
        assertTrue("${outside.toList()}", outside.none())
    }

    private companion object {
        val numbers = listOf("-1", "1e9", "99999999999", "null", "\"a\"", "true", "[]")
    }
}
