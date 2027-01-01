package com.ta7weel.source.social

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.network.WebClient
import com.ta7weel.core.network.WebProblem
import com.ta7weel.source.api.Link
import com.ta7weel.source.api.PostProblem
import com.ta7weel.source.api.Resolution
import java.io.File
import java.net.UnknownHostException
import kotlin.time.Duration.Companion.hours
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** What Ta7weel makes of the answers of `fetch.py`. */
@RunWith(AndroidJUnit4::class)
class SocialDownloadsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val program = Answers()
    private var updatesAsked = 0

    private class Answers : FetchProgram {
        val orders = mutableListOf<JSONObject>()
        val events = mutableListOf<String>()
        override var isHere = true
        var last: (JSONObject) -> String = { "{}" }

        override suspend fun run(order: JSONObject, ytDlp: File, onEvent: (JSONObject) -> Unit): JSONObject {
            orders += order
            events.forEach { onEvent(JSONObject(it)) }
            return JSONObject(last(order))
        }
    }

    private var clock = 1_800_000_000_000L

    /** As after a start of the app. */
    private fun downloads(mayUpdate: Boolean = false): SocialDownloads {
        val offline = WebClient(guard = { null }, version = "1", lookUp = { throw UnknownHostException(it) })
        val ytDlp = YtDlp(context, offline) { it.name }
        return SocialDownloads(
            program,
            ytDlp,
            mayUpdate = {
                updatesAsked++
                mayUpdate
            },
            CoroutineScope(Dispatchers.Unconfined),
            now = { clock }
        )
    }

    private fun resolve(answer: String, address: String = VIDEO): Resolution {
        program.last = { answer }
        val link = checkNotNull(Link.parse(address))
        val source = downloads().sources.single { it.matches(link) }
        return runBlocking { source.resolve(link) }
    }

    private fun problem(kind: String) = """{"event":"problem","kind":"$kind","text":"why"}"""

    /** Android ends programs of apps in the background now and then. */
    @Test
    fun aProgramThatWasEndedIsNoReasonToGiveUp() {
        program.last = { throw ProgramDied("Killed") }
        val problem = assertThrows(SocialProblem::class.java) {
            runBlocking {
                downloads().fetch(SocialPlatform.YouTube, VIDEO, PostChoice(0, "720"), context.cacheDir) { _, _ -> }
            }
        }
        assertEquals(SocialProblem.Kind.Ended, problem.kind)
    }

    @Test
    fun aVideoComesInItsVersionsAndAsSound() {
        val found = resolve(
            """{"event":"found","title":"Me at\nthe zoo","author":"jawed","licence":null,"more":false,"items":[
            {"place":0,"title":"Me at the zoo","thumbnail":"https://i.ytimg.com/vi/a/b.webp","seconds":19,"photo":null,
            "versions":[{"lines":2160,"size":9000},{"lines":1080,"size":5000},{"lines":240,"size":null}],
            "sound":{"size":300}}]}"""
        ) as Resolution.Items
        assertTrue(found.onlyOne)
        assertEquals("Me at the zoo", found.post?.title)
        assertEquals("jawed", found.post?.author)
        assertNull(found.post?.licence)
        assertEquals(listOf("2160p", "1080p", "240p", null), found.items.map { it.label })
        assertEquals(listOf("0/2160", "0/1080", "0/240", "0/sound"), found.items.map { it.choice })
        assertEquals(listOf(9000L, 5000L, null, 300L), found.items.map { it.size })
        assertEquals(listOf("1080p"), found.items.filter { it.isSuggested }.map { it.label })
        assertEquals("Me at the zoo.mp4", found.items.first().name)
        assertEquals("Me at the zoo.m4a", found.items.last().name)
        assertEquals(setOf(VIDEO), found.items.map { it.link.address }.toSet())
    }

    private fun song(ending: String) = resolve(
        """{"event":"found","title":"A song","author":"Ann","licence":"cc-by","more":false,"items":[
        {"place":0,"thumbnail":"https://i1.sndcdn.com/a-t300x300.jpg","seconds":8,"photo":null,"versions":[],
        "sound":{"size":128000,"ext":"$ending"}}]}""",
        "https://on.soundcloud.com/AbC123xyz"
    ) as Resolution.Items

    @Test
    fun aSongIsAnMp3() {
        val item = song("mp3").items.single()
        assertEquals("A song.mp3", item.name)
        assertEquals("audio/mpeg", item.mimeType)
        assertEquals("0/sound", item.choice)
        assertEquals(128_000L, item.size)
        assertNull("Nothing to convert", item.savedAs)
        assertTrue(item.isSuggested)
        assertEquals("https://i1.sndcdn.com/a-t300x300.jpg", item.preview?.address)
    }

    @Test
    fun aSongThatIsNoMp3BecomesOne() {
        for (ending in listOf("m4a", "opus")) {
            val item = song(ending).items.single()
            assertEquals("A song.m4a", item.name)
            assertEquals(FileFormat.Mp3, item.savedAs)
            assertNull("Nobody knows it yet", item.size)
        }
    }

    @Test
    fun aShortLinkCanLeadToAList() =
        assertEquals(Resolution.NotHere, resolve(problem("several"), "https://on.soundcloud.com/AbC123xyz"))

    @Test
    fun aPostWithSeveralPartsLetsYouChooseWhichOnes() {
        val found = resolve(
            """{"event":"found","title":"Three","author":"a","licence":null,"more":true,"items":[
            {"place":0,"thumbnail":null,"seconds":1,"photo":null,"sound":null,
            "versions":[{"lines":1440,"size":3},{"lines":720,"size":2}]},
            {"place":2,"thumbnail":null,"seconds":null,"photo":"jpg","sound":null,"versions":[]},
            {"place":3,"thumbnail":null,"seconds":null,"photo":null,"sound":null,"versions":[{"lines":0,"size":null}]}
            ]}""",
            "https://www.instagram.com/p/BQ0eAlwhDrw/"
        ) as Resolution.Items
        assertFalse(found.onlyOne)
        assertTrue(found.post?.hasMore == true)
        assertEquals(listOf("0/720", "2/photo", "3/0"), found.items.map { it.choice })
        assertEquals(listOf("Three 1.mp4", "Three 2.jpg", "Three 3.mp4"), found.items.map { it.name })
        assertTrue(found.items.all { it.isSuggested && it.label == null })
    }

    @Test
    fun aVideoOfAnUnknownSizeHasNoLabel() {
        val found = resolve(
            """{"event":"found","title":null,"author":null,"licence":null,"more":false,"items":[
            {"place":0,"thumbnail":null,"seconds":null,"photo":null,"sound":null,
            "versions":[{"lines":0,"size":null}]}]}"""
        ) as Resolution.Items
        assertEquals("YouTube.mp4", found.items.single().name)
        assertNull(found.items.single().label)
        assertTrue(found.items.single().isSuggested)
        assertFalse(found.onlyOne)
    }

    @Test
    fun aPhoneWithoutPythonSaysSoAndAsksNobody() {
        program.isHere = false
        assertEquals(Resolution.Refused(PostProblem.OtherPhone), resolve("{}"))
        assertTrue(program.orders.isEmpty())
    }

    @Test
    fun everyProblemHasItsOwnAnswer() {
        val expected = mapOf(
            "busy" to PostProblem.Busy,
            "protected" to PostProblem.Protected,
            "live" to PostProblem.Live,
            "empty" to PostProblem.NoMedia,
            "country" to PostProblem.OtherCountry,
            "private" to PostProblem.Private,
            "gone" to PostProblem.Gone,
            "broken" to PostProblem.NotUnderstood,
            "something new" to PostProblem.NotUnderstood
        )
        for ((kind, answer) in expected) assertEquals(kind, Resolution.Refused(answer), resolve(problem(kind)))
        for (kind in listOf("elsewhere", "refused")) {
            assertEquals(kind, Resolution.Unsupported(ErrorCode.RestrictedPlatform), resolve(problem(kind)))
        }
        val silent = assertThrows(WebProblem::class.java) { resolve(problem("connection")) }
        assertTrue(silent.canRetry)
    }

    @Test
    fun anotherAnswerThanAgreedOnIsAProblem() {
        for (answer in listOf("{}", """{"event":"found"}""", """{"event":"found","items":[{}]}""")) {
            assertThrows(answer, WebProblem::class.java) { resolve(answer) }
        }
    }

    @Test
    fun aChoiceIsFetchedWithItsProgress() = runBlocking {
        val folder = File(context.cacheDir, "job")
        program.events += """{"event":"progress","done":10,"total":null}"""
        program.events += """{"event":"progress","done":20,"total":40}"""
        program.last = {
            """{"event":"done","files":[{"kind":"picture","file":"$folder/p.mp4","plain":false},
            {"kind":"sound","file":"$folder/s.m4a","plain":true}]}"""
        }
        val progress = mutableListOf<Pair<Long, Long?>>()
        val files = downloads().fetch(SocialPlatform.YouTube, VIDEO, PostChoice(1, "720"), folder) { done, total ->
            progress += done to total
        }
        assertEquals(listOf(10L to null, 20L to 40L), progress)
        assertEquals(listOf(FetchedFile.Kind.Picture, FetchedFile.Kind.Sound), files.map { it.kind })
        assertEquals(listOf(false, true), files.map { it.isPlain })
        val order = program.orders.single()
        assertEquals("fetch", order.getString("task"))
        assertEquals("youtube", order.getString("site"))
        assertEquals(1, order.getInt("place"))
        assertEquals("720", order.getString("wanted"))
        assertEquals(folder.path, order.getString("folder"))
    }

    @Test
    fun aFileOutsideOfTheFolderIsNotTaken() {
        program.last = { """{"event":"done","files":[{"kind":"complete","file":"/data/a.mp4"}]}""" }
        assertThrows(IllegalStateException::class.java) {
            runBlocking {
                downloads().fetch(SocialPlatform.X, VIDEO, PostChoice(0, "720"), context.cacheDir) { _, _ -> }
            }
        }
    }

    @Test
    fun onlyAnAnswerThatIsNotUnderstoodLooksForAnUpdate() {
        program.last = { problem("private") }
        val downloads = downloads()
        fun fetch() = assertThrows(SocialProblem::class.java) {
            runBlocking { downloads.fetch(SocialPlatform.X, VIDEO, PostChoice(0, "1"), context.cacheDir) { _, _ -> } }
        }
        fetch()
        assertEquals(0, updatesAsked)
        program.last = { problem("broken") }
        fetch()
        assertEquals(1, updatesAsked)
    }

    @Test
    fun onceADayIsEnoughAlsoWhenTheAppStartsAgain() {
        program.last = { "{}" }
        fun look() = runBlocking { downloads(mayUpdate = true).look(SocialPlatform.X, VIDEO) }
        repeat(3) { look() }
        assertEquals(1, updatesAsked)
        clock += 23.hours.inWholeMilliseconds
        look()
        assertEquals(1, updatesAsked)
        clock += 2.hours.inWholeMilliseconds
        look()
        assertEquals(2, updatesAsked)
        // The clock was wrong, and somebody has set it back.
        clock -= 48.hours.inWholeMilliseconds
        look()
        assertEquals(3, updatesAsked)
    }

    @Test
    fun aChoiceSurvivesAsText() {
        for (choice in listOf(PostChoice(0, "1080"), PostChoice(49, "sound"), PostChoice(3, "photo"))) {
            assertEquals(choice, PostChoice.parse(choice.toString()))
        }
        for (text in listOf("", "0", "0/", "/1080", "0/best", "-1/1080", "0/1080 ", "0/1080/1")) {
            assertNull(text, PostChoice.parse(text))
        }
    }

    private companion object {
        const val VIDEO = "https://www.youtube.com/watch?v=jNQXAC9IVRw"
    }
}
