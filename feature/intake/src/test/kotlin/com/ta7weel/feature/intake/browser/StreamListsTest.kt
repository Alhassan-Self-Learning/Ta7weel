package com.ta7weel.feature.intake.browser

import com.ta7weel.source.api.Link
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Test

class StreamListsTest {
    private fun named(list: String) =
        StreamLists.named(list, "https://cdn.example.net/film/master.m3u8".toHttpUrl()).map { it.toString() }.toSet()

    @Test
    fun aListNamesItsQualitiesAndSounds() {
        val list = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="a",NAME="English",URI="sound/en.m3u8?k=1"
            #EXT-X-STREAM-INF:BANDWIDTH=1000000,RESOLUTION=640x360,AUDIO="a"
            360/index.m3u8

            #EXT-X-STREAM-INF:BANDWIDTH=3000000,RESOLUTION=1280x720,AUDIO="a"
            https://other.example.net/720.m3u8
        """.trimIndent()
        assertEquals(
            setOf(
                "https://cdn.example.net/film/sound/en.m3u8?k=1",
                "https://cdn.example.net/film/360/index.m3u8",
                "https://other.example.net/720.m3u8"
            ),
            named(list)
        )
    }

    @Test
    fun theQualitiesAreReadFromBothKindsOfLists() {
        val hls = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=1,RESOLUTION=640x360,CODECS="avc1"
            a
            #EXT-X-STREAM-INF:BANDWIDTH=2,RESOLUTION=1920x1080
            b
            #EXT-X-STREAM-INF:BANDWIDTH=3,RESOLUTION=1920x1080
            c
            #EXT-X-I-FRAME-STREAM-INF:BANDWIDTH=3,RESOLUTION=100x50,URI="d"
        """.trimIndent()
        assertEquals(listOf(1080, 360), StreamLists.qualities(hls))
        val dash = """<MPD><AdaptationSet maxWidth="720"><Representation id="0" width="720" height="1280"/>
            <Representation height="640" bandwidth="1" width="360"/><Representation id="a" bandwidth="2"/>
            </AdaptationSet></MPD>"""
        assertEquals("Upright ones have a name as well", listOf(720, 360), StreamLists.qualities(dash))
        assertEquals(emptyList<Int>(), StreamLists.qualities("<html>"))
    }

    @Test
    fun anythingElseNamesNothing() {
        listOf("", "<html>\nhttps://a.example.org/b\n</html>", "<MPD><BaseURL>a</BaseURL></MPD>").forEach {
            assertEquals(emptySet<String>(), named(it))
        }
    }

    @Test
    fun aVideoIsNamedAfterItsPage() {
        fun name(title: String?, address: String, number: Int = 1) =
            PageViewModel.nameOf(title, PageFind.Media(checkNotNull(Link.parse(address)), false), number)
        assertEquals("Nizwa fort.mp4", name("Nizwa fort", "https://a.example.org/8f3a.mp4"))
        assertEquals("قلعة نزوى 2.webm", name("قلعة نزوى", "https://a.example.org/8f3a.webm", 2))
        assertEquals("A stream gets its ending later", "Nizwa fort", name("Nizwa fort", "https://a.example.org/m.m3u8"))
        assertEquals("Nizwa fort.mp3", name("Nizwa fort", "https://a.example.org/8f3a.mp3"))
        assertEquals("Nizwa fort 3.jpg", name("Nizwa fort", "https://a.example.org/8f3a.jpg", 3))
        assertEquals("8f3a.mp4", name(" ", "https://a.example.org/8f3a.mp4"))
        assertEquals("trip.mp4", name("trip.mp4", "https://a.example.org/get?id=1"))
        assertEquals("a_b.mp4", name("../a/b", "https://a.example.org/1.mp4").removePrefix(".._"))
    }
}
