package com.ta7weel.feature.intake.browser

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.MediaKind
import com.ta7weel.core.network.WebProblem
import com.ta7weel.source.api.Link
import com.ta7weel.testing.NoNetworkRule
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** What the sheet offers, after the site was asked. */
@RunWith(AndroidJUnit4::class)
class FindCheckTest {
    @get:Rule
    val noNetwork = NoNetworkRule()

    private val answers = mutableMapOf<String, suspend (Request) -> Response>()
    private val asked = CopyOnWriteArrayList<Request>()
    private val check = FindCheck { request, use ->
        asked += request
        use(answers.getValue(request.url.encodedPath)(request))
    }

    private fun answer(path: String, type: String, body: Buffer, code: Int = 200) {
        answers[path] = { request ->
            Response.Builder().request(request).protocol(Protocol.HTTP_2).code(code).message("")
                .header("Content-Type", type)
                .body(body.asResponseBody(type.toMediaType(), body.size)).build()
        }
    }

    private fun answer(path: String, type: String, body: String, code: Int = 200) =
        answer(path, type, Buffer().writeUtf8(body), code)

    private fun mp4(path: String) =
        answer(path, "video/mp4", Buffer().writeInt(24).writeUtf8("ftypisom").writeInt(0).writeUtf8("isommp42"), 206)

    private fun video(path: String, isStream: Boolean = false, scheme: String = "https") = PageFind.Media(
        checkNotNull(Link.parse("$scheme://site.example.org$path")),
        isStream,
        referer = "https://news.example.org/"
    )

    private fun Offer.paths() = finds.map { it.link.address.substringAfter(".org") }

    @Test
    fun onlyVideosAreLeft() = runTest {
        mp4("/film.mp4")
        mp4("/get")
        answer("/page", "text/html", "<!doctype html><html><body>A page</body></html>")
        answer("/gone.mp4", "text/html", "<html>Not here any more</html>")
        answer("/message", "application/json", "{\"error\": 1}")
        answer("/empty", "video/mp4", "")
        val finds = listOf("/page", "/film.mp4", "/gone.mp4", "/get", "/message", "/empty").map { video(it) }
        val offer = check.check(finds)
        assertEquals(listOf("/film.mp4", "/get"), offer.paths())
        assertEquals("Nothing was refused", false, offer.isIncomplete)
    }

    @Test
    fun aSoundIsASoundAndAPictureIsNotAskedAbout() = runTest {
        answer("/song", "audio/mpeg", Buffer().writeUtf8("ID3").write(ByteArray(40)), 206)
        val picture = video("/castle.jpg").copy(kind = MediaKind.Image)
        val offer = check.check(listOf(video("/song"), picture))
        assertEquals(listOf(MediaKind.Audio, MediaKind.Image), offer.finds.map { (it as PageFind.Media).kind })
        assertEquals(listOf("/song"), asked.map { it.url.encodedPath })
    }

    @Test
    fun theQualitiesOfAStreamCanBeChosen() = runTest {
        fun quality(size: String) = "#EXT-X-STREAM-INF:BANDWIDTH=1,RESOLUTION=$size\n/$size.m3u8\n"
        answer("/two.m3u8", "a/b", "#EXTM3U\n" + quality("640x360") + quality("1280x720"))
        answer("/one.m3u8", "a/b", "#EXTM3U\n" + quality("640x360"))
        val finds = check.check(listOf(video("/two.m3u8", true), video("/one.m3u8", true))).finds
        assertEquals(listOf(listOf(720, 360), emptyList()), finds.map { (it as PageFind.Media).qualities })
    }

    /** It would only become a task that waits for hours. */
    @Test
    fun whatTheSiteRefusesIsNotOffered() = runTest {
        mp4("/film.mp4")
        answer("/forbidden.mp4", "text/html", "No", 403)
        answer("/busy.mp4", "text/html", "Later", 503)
        answers["/broken.mp4"] =
            { throw WebProblem(ErrorCode.ServerProblem, "Broke", canRetry = true, isPassing = true) }
        answers["/silent.mp4"] = { awaitCancellation() }
        listOf("/forbidden.mp4", "/busy.mp4", "/broken.mp4", "/silent.mp4").forEach {
            assertEquals(it, Offer(emptyList(), isIncomplete = true), check.check(listOf(video(it))))
        }
        val offer = check.check(listOf(video("/forbidden.mp4"), video("/film.mp4")))
        assertEquals(listOf("/film.mp4") to true, offer.paths() to offer.isIncomplete)
    }

    @Test
    fun theSiteIsAskedAsTheDownloadDoesIt() = runTest {
        mp4("/film.mp4")
        check.check(listOf(video("/film.mp4")))
        val request = asked.single()
        assertEquals("https://news.example.org/", request.headers["Referer"])
        assertEquals("bytes=0-8191", request.headers["Range"])
        assertNull(request.headers["Cookie"])
    }

    @Test
    fun theQualitiesOfAStreamAreOneVideo() = runTest {
        val type = "application/vnd.apple.mpegurl"
        answer("/master.m3u8", type, "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\n/big.m3u8\n")
        answer("/big.m3u8", type, "#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4,\n/1.ts\n")
        answer("/other.mpd", "application/dash+xml", "<?xml version=\"1.0\"?>\n<MPD></MPD>")
        answer("/page.m3u8", "text/html", "<html></html>")
        val streams = listOf("/big.m3u8", "/master.m3u8", "/other.mpd", "/page.m3u8").map { video(it, isStream = true) }
        assertEquals(listOf("/master.m3u8", "/other.mpd"), check.check(streams).paths())
    }

    /** A video element can play a stream whose address does not say so. */
    @Test
    fun aStreamWithoutAnEndingIsNoticed() = runTest {
        answer("/play", "application/x-mpegurl", "#EXTM3U\n#EXT-X-TARGETDURATION:4\n")
        assertTrue((check.check(listOf(video("/play"))).finds.single() as PageFind.Media).isStream)
    }

    @Test
    fun nothingIsAskedWithoutEncryptionBeforeTheUserWasWarned() = runTest {
        val open = video("/film.mp4", scheme = "http")
        assertEquals(Offer(listOf(open)), check.check(listOf(open)))
        assertEquals(emptyList<Request>(), asked.toList())
    }
}
