package com.ta7weel.source.open

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.source.api.PostProblem
import com.ta7weel.source.api.Resolution
import com.ta7weel.source.open.Platforms.Companion.file
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PeerTubeResolverTest {
    @get:Rule
    val platforms = Platforms()

    private val uuid = "9c9de5e8-0a1e-484a-b099-e80766180a6d"
    private val page = "https://framatube.org/videos/watch/$uuid"
    private val video = file("peertube-video.json")

    private fun answer(body: String, host: String = "framatube.org") =
        platforms.answer("$host/api/v1/videos/$uuid", body)

    @Test
    fun offersEveryQualityAndSuggestsTheUsualOne() {
        answer(video)
        val found = platforms.items(page)
        assertTrue(found.onlyOne)
        assertEquals(listOf("2160p", "1080p", "480p"), found.items.map { it.label })
        assertEquals("What is PeerTube? 1080p.mp4", found.items.single { it.isSuggested }.name)
        assertEquals("https://framatube.org/download/web-videos/a-2160.mp4", found.addresses.first())
        assertEquals(65_000_000L, found.items[1].size)
        assertEquals("Framasoft" to "Attribution - Share Alike", found.post?.author to found.post?.licence)
    }

    @Test
    fun aVideoWithDownloadsTurnedOffIsRefused() {
        val off = Resolution.Refused(PostProblem.DownloadsOff)
        answer(video.replace("\"downloadEnabled\": true", "\"downloadEnabled\": false"))
        assertEquals(off, platforms.resolve(page))
        assertEquals(off, platforms.resolve("https://framatube.org/static/streaming-playlists/hls/$uuid/a.m3u8"))
        answer(video.replace("\"downloadEnabled\": true,", ""))
        assertEquals("Silence is no permission", off, platforms.resolve(page))
    }

    /** The player gets these files also when downloads are off, and their names do not say which video it is. */
    @Test
    fun aFileOutOfThePlayerIsNoWayAroundIt() {
        listOf("static/web-videos/a-480.mp4", "static/webseed/a-480.mp4", "download/videos/a-480.mp4").forEach {
            val answer = platforms.resolve("https://framatube.org/$it")
            assertEquals(it, Resolution.Refused(PostProblem.NeedsPage), answer)
        }
        assertTrue(platforms.asked.isEmpty())
        platforms.runs("tube.example.org", "peertube")
        val unlisted = platforms.resolve("https://tube.example.org/static/web-videos/a-480.mp4")
        assertEquals(Resolution.Refused(PostProblem.NeedsPage), unlisted)
        assertEquals(Resolution.NotHere, platforms.resolve("https://example.org/static/videos/a.mp4"))
    }

    @Test
    fun privateVideosAndBroadcastsAreRefused() {
        listOf(3, 4, 5).forEach {
            answer(video.replace("\"privacy\": {\"id\": 1", "\"privacy\": {\"id\": $it"))
            assertEquals(Resolution.Refused(PostProblem.Private), platforms.resolve(page))
        }
        answer(video.replace("\"isLive\": false", "\"isLive\": true"))
        assertEquals(Resolution.Refused(PostProblem.Live), platforms.resolve(page))
    }

    /** The other server shows a copy, and its answer can be old. */
    @Test
    fun theServerOfTheAuthorDecides() {
        platforms.runs("tube.example.org", "peertube")
        answer(video.replace("\"isLocal\": true", "\"isLocal\": false"), host = "tube.example.org")
        answer(video.replace("\"downloadEnabled\": true", "\"downloadEnabled\": false"))
        val copy = "https://tube.example.org/w/$uuid"
        assertEquals(Resolution.Refused(PostProblem.DownloadsOff), platforms.resolve(copy))
        answer(video)
        assertEquals(3, platforms.items(copy).items.size)
    }

    @Test
    fun soundThatIsKeptApartIsPutBack() {
        val split = "11111111-2222-4333-8444-555555555555"
        platforms.answer("framatube.org/api/v1/videos/$split", file("peertube-split.json"))
        val found = platforms.items("https://framatube.org/w/$split")
        val address = platforms.origin("framatube.org") + "/download/videos/generate/77?videoFileIds=21&videoFileIds=22"
        assertEquals(address, found.addresses[0])
        assertEquals(listOf("Sound apart 720p.mp4", "Sound apart.m4a"), found.names)
        assertEquals(listOf(true, false), found.items.map { it.isSuggested })
        assertEquals("An unknown licence is none", null, found.post?.licence)
    }

    /** Before version 7, servers did not say what is in a file. */
    @Test
    fun olderServersWork() {
        answer(video.replace(Regex("\"hasAudio\": true, \"hasVideo\": true,"), ""))
        assertEquals(3, platforms.items(page).items.size)
    }
}
