package com.ta7weel.source.social

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.network.WebClient
import com.ta7weel.core.network.WebTunnel
import com.ta7weel.source.api.Link
import com.ta7weel.source.api.PostProblem
import com.ta7weel.source.api.Resolution
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.Socket
import java.security.KeyStore
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import kotlin.random.Random
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The real Python with the real yt-dlp, on Android. Every address of a platform leads to a server inside this test, which has
 * certificates of its own, so nothing goes to the platform.
 */
@RunWith(AndroidJUnit4::class)
class PythonOnDeviceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val server = MockWebServer()
    private val asked = CopyOnWriteArrayList<String>()
    private val film = byteArrayOf(0, 0, 0, 16) + "ftypisom".encodeToByteArray() + Random(1).nextBytes(FILM)
    private val still = byteArrayOf(-1, -40, -1, -32) + Random(2).nextBytes(STILL)
    private var post = POST
    private var player = PLAYER
    private var song = song(MP3)
    private var isSlow = false
    private var hasIpv6 = false

    @Volatile
    private var turnedAway: WebTunnel.Way? = null

    @Volatile
    private var lastWay = WebTunnel.Way.Usual
    private val folder = File(context.cacheDir, "post")

    private val program = PythonProgram(
        context,
        openDoor = {
            WebTunnel { host, _, way ->
                asked += host
                if (way == WebTunnel.Way.OnlyIpv6 && !hasIpv6) throw IOException("No IPv6")
                lastWay = way
                Socket(InetAddress.getByName("127.0.0.1"), server.port)
            }
        },
        certificatesOfPhone = { asset("test-authority.pem") }
    )

    private fun asset(name: String) =
        InstrumentationRegistry.getInstrumentation().context.assets.open(name).use { it.readBytes() }

    private fun ytDlp(releases: String = "http://127.0.0.1:1") = YtDlp(
        context,
        WebClient(guard = { null }, version = "1", isAllowed = { true }),
        releases
    ) { program.run(org.json.JSONObject().put("task", "check"), it).optString("version") }

    private fun downloads() = SocialDownloads(program, ytDlp(), mayUpdate = { false }, CoroutineScope(Dispatchers.IO))

    @Before
    fun start() {
        File(context.noBackupFilesDir, "yt-dlp").deleteRecursively()
        folder.deleteRecursively()
        folder.mkdirs()
    }

    @After
    fun close() = server.close()

    private fun startSites() {
        val keys = KeyStore.getInstance("PKCS12")
            .apply { load(ByteArrayInputStream(asset("test-server.p12")), PASSWORD) }
        val managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
            .apply { init(keys, PASSWORD) }.keyManagers
        server.useHttps(SSLContext.getInstance("TLS").apply { init(managers, null, null) }.socketFactory)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                return when {
                    path.endsWith("/guest/activate.json") -> json("""{"guest_token":"1"}""")

                    path.endsWith("/TweetResultByRestId") -> json(post)

                    path.endsWith(".mp4") -> film(request.headers["Range"])

                    path == "/watch" -> MockResponse.Builder().body(PAGE).build()

                    path == "/youtubei/v1/player" -> json(if (lastWay == turnedAway) NOT_A_BOT else player)

                    path == "/videoplayback" -> film(request.headers["Range"])

                    path == "/media/P" && request.url.queryParameter("name") == "orig" ->
                        MockResponse.Builder().body(Buffer().write(still)).build()

                    path == "/AbC123" ->
                        MockResponse.Builder().code(302).setHeader("Location", "$SONG?si=1").build()

                    path == "/" -> MockResponse.Builder().body(START_PAGE).build()

                    path == "/assets/0-a.js" -> MockResponse.Builder().body("a({client_id:\"$CLIENT\"})").build()

                    path == "/resolve" && request.url.queryParameter("client_id") == CLIENT -> json(song)

                    path == "/media/mp3" -> json("""{"url":"https://cf-media.sndcdn.com/x.128.mp3"}""")

                    path == "/media/aac" ->
                        json("""{"url":"https://playback.media-streaming.soundcloud.cloud/x/playlist.m3u8"}""")

                    path == "/x.128.mp3" -> film(request.headers["Range"])

                    path == "/x/playlist.m3u8" -> MockResponse.Builder().body(PIECES).build()

                    path in listOf("/x/start", "/x/one", "/x/two") ->
                        MockResponse.Builder().body(path.substringAfterLast('/')).build()

                    // Also the page of the song itself, which nobody needs.
                    else -> MockResponse.Builder().code(404).build()
                }
            }
        }
        server.start()
    }

    private fun json(text: String) =
        MockResponse.Builder().setHeader("Content-Type", "application/json").body(text).build()

    private fun film(range: String?): MockResponse {
        val start = range?.removePrefix("bytes=")?.substringBefore('-')?.toInt() ?: 0
        val answer = MockResponse.Builder().body(Buffer().write(film, start, film.size - start))
        if (range != null) {
            answer.code(206).setHeader("Content-Range", "bytes $start-${film.size - 1}/${film.size}")
        }
        if (isSlow) answer.throttleBody(SLOW_BYTES, 1, TimeUnit.SECONDS)
        return answer.build()
    }

    private fun running() = File("/proc").listFiles { file -> file.name.all(Char::isDigit) }.orEmpty().count {
        try {
            File(it, "cmdline").readText().contains("libpythonrun")
        } catch (_: IOException) {
            false
        }
    }

    @Test
    fun theYtDlpOfTheAppStarts() = runBlocking {
        val ytDlp = ytDlp()
        val answer = program.run(org.json.JSONObject().put("task", "check"), ytDlp.folder())
        assertEquals("ready", answer.getString("event"))
        // yt-dlp writes 2026.01.02, and its release is named the same.
        assertEquals(ytDlp.version(), answer.getString("version"))
        assertTrue(asked.isEmpty())
    }

    @Test
    fun theJavaScriptThatYouTubeNeedsRuns() {
        val engine = File(context.applicationInfo.nativeLibraryDir, "libqjs.so").path
        val process = ProcessBuilder(engine, "-e", "print([1, 2, 3].map(n => n ** 2).join())").start()
        assertEquals("1,4,9", process.inputStream.bufferedReader().readText().trim())
        assertEquals(0, process.waitFor())
    }

    @Test
    fun aPostIsReadAndItsVideoSaved() = runBlocking {
        startSites()
        val downloads = downloads()
        val link = checkNotNull(Link.parse(ADDRESS))
        val found = downloads.sources.single { it.matches(link) }.resolve(link) as Resolution.Items
        assertEquals("Somebody", found.post?.author)
        assertEquals(listOf("720p", "270p"), found.items.map { it.label })
        assertEquals(listOf("0/720", "0/270"), found.items.map { it.choice })

        val heard = CopyOnWriteArrayList<Long>()
        val file = downloads.fetch(SocialPlatform.X, ADDRESS, PostChoice(0, "720"), folder) { done, _ -> heard += done }
            .single()
        assertTrue(file.isPlain)
        assertEquals(FetchedFile.Kind.Complete, file.kind)
        assertArrayEquals(film, file.file.readBytes())
        assertEquals(film.size.toLong(), heard.last())
        assertEquals(setOf("api.x.com", "x.com", "video.twimg.com"), asked.toSet())
        assertEquals(0, running())
    }

    @Test
    fun aPhotoIsSavedInTheSizeThatWasUploaded() = runBlocking {
        startSites()
        post = PHOTOS
        val downloads = downloads()
        val link = checkNotNull(Link.parse("$ADDRESS/photo/1"))
        val found = downloads.sources.single { it.matches(link) }.resolve(link) as Resolution.Items
        assertEquals(listOf("0/photo", "1/photo"), found.items.map { it.choice })
        val file = downloads.fetch(SocialPlatform.X, link.address, PostChoice(0, PostChoice.PHOTO), folder) { _, _ -> }
            .single()
        assertTrue(file.isPlain)
        assertArrayEquals(still, file.file.readBytes())
    }

    @Test
    fun aVideoOfYouTubeIsSavedAsPictureAndSound() = runBlocking {
        startSites()
        val downloads = downloads()
        val link = checkNotNull(Link.parse(VIDEO))
        val found = downloads.sources.single { it.matches(link) }.resolve(link) as Resolution.Items
        assertEquals("A film", found.post?.title)
        assertEquals(listOf("0/1080", "0/360", "0/sound"), found.items.map { it.choice })
        val files = downloads.fetch(SocialPlatform.YouTube, VIDEO, PostChoice(0, "360"), folder) { _, _ -> }
        assertEquals(listOf(FetchedFile.Kind.Picture, FetchedFile.Kind.Sound), files.map { it.kind })
        files.forEach { assertArrayEquals(film, it.file.readBytes()) }
        assertEquals(setOf("www.youtube.com", "r1.googlevideo.com"), asked.toSet())
    }

    @Test
    fun youTubeIsAskedFromTheOtherAddressWhenItTurnsOneAway() = runBlocking {
        startSites()
        hasIpv6 = true
        val link = checkNotNull(Link.parse(VIDEO))
        for (way in WebTunnel.Way.entries) {
            turnedAway = way
            val downloads = downloads()
            assertTrue("$way", downloads.sources.single { it.matches(link) }.resolve(link) is Resolution.Items)
            val files = downloads.fetch(SocialPlatform.YouTube, VIDEO, PostChoice(0, "360"), folder) { _, _ -> }
            assertEquals(2, files.size)
            assertNotEquals(way, lastWay)
        }
    }

    @Test
    fun aGifIsSavedFromALinkThatCallsItAVideo() = runBlocking {
        startSites()
        post = GIF
        val downloads = downloads()
        val link = checkNotNull(Link.parse("$ADDRESS/video/1"))
        val found = downloads.sources.single { it.matches(link) }.resolve(link) as Resolution.Items
        assertEquals(listOf("0/0"), found.items.map { it.choice })
        val file = downloads.fetch(SocialPlatform.X, link.address, PostChoice(0, "0"), folder) { _, _ -> }.single()
        assertArrayEquals(film, file.file.readBytes())
    }

    @Test
    fun aSongBehindAShortLinkIsSavedAsMp3() = runBlocking {
        startSites()
        song = song(MP3, AAC)
        val downloads = downloads()
        val link = checkNotNull(Link.parse(SHORT))
        val item = (downloads.sources.single { it.matches(link) }.resolve(link) as Resolution.Items).items.single()
        assertEquals("A song.mp3", item.name)
        assertNull(item.savedAs)
        val file = downloads.fetch(SocialPlatform.SoundCloud, SHORT, SOUND, folder) { _, _ -> }.single()
        assertTrue(file.isPlain)
        assertEquals("mp3", file.file.extension)
        assertArrayEquals(film, file.file.readBytes())
        assertTrue("$asked", asked.all { it.endsWith("soundcloud.com") || it.endsWith(".sndcdn.com") })
    }

    @Test
    fun aSongWithoutAnMp3IsLoadedInItsPieces() = runBlocking {
        startSites()
        song = song(AAC)
        val downloads = downloads()
        val link = checkNotNull(Link.parse(SONG))
        val item = (downloads.sources.single { it.matches(link) }.resolve(link) as Resolution.Items).items.single()
        assertEquals("A song.m4a" to FileFormat.Mp3, item.name to item.savedAs)
        val file = downloads.fetch(SocialPlatform.SoundCloud, SONG, SOUND, folder) { _, _ -> }.single()
        assertFalse("It still has to be packed", file.isPlain)
        assertEquals(FetchedFile.Kind.Sound, file.kind)
        assertEquals("startonetwo", file.file.readText())
    }

    @Test
    fun aSongThatIsProtectedOrOnlyASampleIsRefused() = runBlocking {
        startSites()
        val link = checkNotNull(Link.parse(SONG))
        val expected = mapOf(
            AAC.replace("\"hls\"", "\"ctr-encrypted-hls\"") to PostProblem.Protected,
            MP3.replace("\"snipped\":false", "\"snipped\":true") to PostProblem.Private
        )
        for ((stream, problem) in expected) {
            song = song(stream)
            val answer = downloads().sources.single { it.matches(link) }.resolve(link)
            assertEquals(Resolution.Refused(problem), answer)
        }
    }

    @Test
    fun youTubeSaysWhyItGivesNothing() = runBlocking {
        startSites()
        player = NOT_A_BOT
        val link = checkNotNull(Link.parse(VIDEO))
        val answer = downloads().sources.single { it.matches(link) }.resolve(link)
        assertEquals(Resolution.Refused(PostProblem.Busy), answer)
    }

    @Test
    fun ytDlpCanStartTheEngineForJavaScript() = runBlocking {
        val answer = program.run(org.json.JSONObject().put("task", "check"), ytDlp().folder())
        assertEquals("0.19.0", answer.optString("engine"))
    }

    @Test
    fun aPausedDownloadEndsPythonAndGoesOnWhereItWas() = runBlocking {
        startSites()
        isSlow = true
        val downloads = downloads()
        val choice = PostChoice(0, "720")
        var done = 0L
        val work = launch(Dispatchers.IO) {
            downloads.fetch(SocialPlatform.X, ADDRESS, choice, folder) { now, _ -> done = now }
        }
        withTimeout(2.minutes) { while (done < SLOW_BYTES) delay(50.milliseconds) }
        assertEquals(1, running())
        withTimeout(2.seconds) { work.cancelAndJoin() }
        delay(500.milliseconds)
        assertEquals(0, running())

        val begun = folder.listFiles().orEmpty().sumOf { it.length() }
        assertTrue("$begun", begun in 1 until film.size)
        isSlow = false
        val file = downloads.fetch(SocialPlatform.X, ADDRESS, choice, folder) { _, _ -> }.single()
        assertArrayEquals(film, file.file.readBytes())
        val ranges = generateSequence { server.takeRequest(0, TimeUnit.SECONDS) }
            .filter { it.url.encodedPath.endsWith(".mp4") }.map { it.headers["Range"] }.toList()
        assertTrue("$ranges", ranges.last().orEmpty().matches(Regex("bytes=[1-9]\\d*-")))
    }

    @Test
    fun aProtectedPostSaysSo() = runBlocking {
        startSites()
        post = """{"data":{"tweetResult":{"result":{"__typename":"TweetUnavailable","reason":"Protected"}}}}"""
        val link = checkNotNull(Link.parse(ADDRESS))
        val answer = downloads().sources.single { it.matches(link) }.resolve(link)
        assertEquals(Resolution.Refused(PostProblem.Private), answer)
    }

    @Test
    fun aSiteWithAnotherCertificateGetsNothing() = runBlocking {
        startSites()
        val strict = PythonProgram(
            context,
            openDoor = { WebTunnel { _, _, _ -> Socket(InetAddress.getByName("127.0.0.1"), server.port) } }
        )
        // The list of the certificates is only written once for each program.
        val downloads = SocialDownloads(strict, ytDlp(), mayUpdate = { false }, CoroutineScope(Dispatchers.IO))
        val problem = try {
            downloads.look(SocialPlatform.X, ADDRESS)
            null
        } catch (e: SocialProblem) {
            e
        }
        assertEquals(SocialProblem.Kind.Connection, problem?.kind)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun aNewerYtDlpTakesItsPlaceOnlyIfItStarts() = runBlocking {
        val whole = context.assets.open("${YtDlp.ASSETS}/yt-dlp").use { it.readBytes() }
        val releases = mapOf(
            "2097.1.1" to renamed(whole, "2097.1.1"),
            "2098.1.1" to renamed(whole, "2098.1.1", damaged = "yt_dlp/YoutubeDL.py")
        )
        var latest = "2097.1.1"
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                val program = releases.getValue(latest)
                return when {
                    path.endsWith("/latest") ->
                        MockResponse.Builder().code(302).setHeader("Location", "/tag/$latest").build()

                    path.endsWith("/SHA2-256SUMS") ->
                        MockResponse.Builder().body("${YtDlp.sha256(program)}  yt-dlp\n").build()

                    path.endsWith("/yt-dlp") -> MockResponse.Builder().body(Buffer().write(program)).build()

                    else -> MockResponse.Builder().build()
                }
            }
        }
        server.start()
        val ytDlp = ytDlp("http://127.0.0.1:${server.port}")
        assertTrue(ytDlp.update())
        assertEquals("2097.1.1", ytDlp.version())
        latest = "2098.1.1"
        assertFalse(ytDlp.update())
        assertEquals("2097.1.1", ytDlp.version())
    }

    private fun renamed(program: ByteArray, version: String, damaged: String? = null): ByteArray {
        val bytes = ByteArrayOutputStream()
        val start = program.indexOf('\n'.code.toByte()) + 1
        ZipInputStream(ByteArrayInputStream(program, start, program.size - start)).use { from ->
            ZipOutputStream(bytes).use { to ->
                generateSequence { from.nextEntry }.forEach { entry ->
                    to.putNextEntry(ZipEntry(entry.name))
                    when (entry.name) {
                        "yt_dlp/version.py" -> to.write(
                            from.readBytes().decodeToString()
                                .replace(Regex("__version__ = '.*'"), "__version__ = '$version'").toByteArray()
                        )

                        damaged -> to.write("this is no Python".toByteArray())

                        else -> from.copyTo(to)
                    }
                }
            }
        }
        return bytes.toByteArray()
    }

    private companion object {
        const val ADDRESS = "https://x.com/somebody/status/1234567890123456789"
        const val VIDEO = "https://youtu.be/abcdefghijk"
        const val SONG = "https://soundcloud.com/ann/a-song"
        const val SHORT = "https://on.soundcloud.com/AbC123"
        val SOUND = PostChoice(0, PostChoice.SOUND)
        const val CLIENT = "abcdefghijklmnopqrstuvwxyz012345"
        const val START_PAGE = """<script crossorigin src="https://a-v2.sndcdn.com/assets/0-a.js"></script>"""
        const val MP3 = """{"url":"https://api-v2.soundcloud.com/media/mp3","preset":"mp3_1_0","snipped":false,
            "format":{"protocol":"progressive","mime_type":"audio/mpeg"},"quality":"sq"}"""
        const val AAC = """{"url":"https://api-v2.soundcloud.com/media/aac","preset":"aac_160k","snipped":false,
            "format":{"protocol":"hls","mime_type":"audio/mp4; codecs=\"mp4a.40.2\""},"quality":"sq"}"""
        val PIECES = """
            #EXTM3U
            #EXT-X-VERSION:6
            #EXT-X-TARGETDURATION:4
            #EXT-X-MAP:URI="start"
            #EXTINF:4,
            one
            #EXTINF:4,
            two
            #EXT-X-ENDLIST
        """.trimIndent()

        fun song(vararg streams: String) = """{"id":1,"title":"A song","duration":8000,"policy":"ALLOW",
            "user":{"id":2,"username":"Ann"},"artwork_url":"https://i1.sndcdn.com/artworks-x-large.jpg",
            "media":{"transcodings":[${streams.joinToString()}]}}"""
        const val FILM = 3_000_000
        const val STILL = 300_000

        /** With the twelve bytes that make it look like a film. */
        const val FILE = FILM + 12
        const val SLOW_BYTES = 200_000L
        val PASSWORD = "test".toCharArray()
        val POST = """
            {"data":{"tweetResult":{"result":{"__typename":"Tweet",
            "core":{"user_results":{"result":{"legacy":{"name":"Somebody","screen_name":"somebody"}}}},
            "legacy":{"full_text":"A film","id_str":"1234567890123456789","extended_entities":{"media":[
            {"id_str":"1","type":"video","media_url_https":"https://pbs.twimg.com/media/a.jpg",
            "video_info":{"duration_millis":10000,"variants":[
            {"bitrate":256000,"content_type":"video/mp4","url":"https://video.twimg.com/a/vid/480x270/small.mp4"},
            {"bitrate":2176000,"content_type":"video/mp4","url":"https://video.twimg.com/a/vid/1280x720/large.mp4"}
            ]}}]}}}}}}
        """.trimIndent()

        /** X keeps a GIF as a film without sound, and says nothing about its size. */
        val GIF = """
            {"data":{"tweetResult":{"result":{"__typename":"Tweet",
            "legacy":{"full_text":"A GIF","id_str":"1234567890123456789","extended_entities":{"media":[
            {"id_str":"1","type":"animated_gif","media_url_https":"https://pbs.twimg.com/tweet_video_thumb/G.jpg",
            "video_info":{"aspect_ratio":[16,9],"variants":[
            {"bitrate":0,"content_type":"video/mp4","url":"https://video.twimg.com/tweet_video/G.mp4"}]}}]}}}}}}
        """.trimIndent()

        const val NOT_A_BOT = """{"playabilityStatus":{"status":"LOGIN_REQUIRED",
            "reason":"Sign in to confirm you\u2019re not a bot"}}"""
        const val PAGE = """<html><script>var ytInitialData = {"contents":{"a":1}};</script></html>"""
        val PLAYER = """
            {"playabilityStatus":{"status":"OK"},
            "videoDetails":{"videoId":"abcdefghijk","title":"A film","author":"Somebody","lengthSeconds":"10"},
            "streamingData":{"adaptiveFormats":[
            {"itag":137,"url":"https://r1.googlevideo.com/videoplayback?itag=137","width":1920,"height":1080,
            "mimeType":"video/mp4; codecs=\"avc1.640028\"","bitrate":4000000,"contentLength":"$FILE"},
            {"itag":134,"url":"https://r1.googlevideo.com/videoplayback?itag=134","width":640,"height":360,
            "mimeType":"video/mp4; codecs=\"avc1.4d401e\"","bitrate":600000,"contentLength":"$FILE"},
            {"itag":140,"url":"https://r1.googlevideo.com/videoplayback?itag=140","audioQuality":"AUDIO_QUALITY_MEDIUM",
            "mimeType":"audio/mp4; codecs=\"mp4a.40.2\"","bitrate":130000,"contentLength":"$FILE"}]}}
        """.trimIndent()

        /** With a link in the text, because yt-dlp alone would follow that one. */
        val PHOTOS = """
            {"data":{"tweetResult":{"result":{"__typename":"Tweet",
            "legacy":{"full_text":"Photos","id_str":"1234567890123456789",
            "entities":{"urls":[{"expanded_url":"https://example.org/page"}]},"extended_entities":{"media":[
            {"id_str":"1","type":"photo","media_url_https":"https://pbs.twimg.com/media/P.jpg",
            "original_info":{"width":4000,"height":3000}},
            {"id_str":"2","type":"photo","media_url_https":"https://pbs.twimg.com/media/R.png",
            "original_info":{"width":40,"height":30}}]}}}}}}
        """.trimIndent()
    }
}
