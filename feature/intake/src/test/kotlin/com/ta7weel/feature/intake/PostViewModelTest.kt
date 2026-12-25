package com.ta7weel.feature.intake

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.jobs.NewJob
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.JobKind
import com.ta7weel.core.network.WebClient
import com.ta7weel.core.network.WebProblem
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.DownloadOptions
import com.ta7weel.engine.api.PickedFile
import com.ta7weel.source.api.Link
import com.ta7weel.source.api.Post
import com.ta7weel.source.api.PostProblem
import com.ta7weel.source.api.RemoteItem
import com.ta7weel.source.api.Resolution
import com.ta7weel.testing.NoNetworkRule
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class PostViewModelTest {
    @get:Rule
    val network = NoNetworkRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val platform = FakePlatform()
    private val submitted = mutableListOf<Pair<String, List<NewJob>>>()
    private val starter = DownloadStarter(context) { title, jobs -> submitted += title to jobs }
    private val sources = platform.sources(context)
    private val model = PostViewModel({ sources }, starter, WebClient({ null }, "1"))

    private fun link(address: String) = checkNotNull(Link.parse(address))

    private fun item(name: String?, address: String = "https://cdn.example.org/$name", size: Long? = null) =
        RemoteItem(link(address), name, size, mimeType = null)

    private fun settled(): PostState {
        val end = System.nanoTime() + 10_000_000_000
        while (model.state.value == PostState.Looking) {
            check(System.nanoTime() < end) { "Still looking" }
            shadowOf(context.mainLooper).idle()
            Thread.sleep(2)
        }
        return model.state.value
    }

    private fun open(address: String = "https://bsky.app/profile/a/post/1"): PostState {
        model.open(link(address))
        return settled()
    }

    private fun picked() = (model.state.value as PostState.Found).picked

    @Test
    fun everythingIsPickedUntilTheUserSaysOtherwise() {
        platform.answer = { Resolution.Items(listOf(item("a.jpg"), item("b.jpg"), item("c.mp4"))) }
        assertEquals(setOf(0, 1, 2), (open() as PostState.Found).picked)
        model.pick(1, false)
        assertEquals(setOf(0, 2), picked())
        model.pickNone()
        assertEquals(emptySet<Int>(), picked())
        model.start(isPrivate = false)
        assertTrue("Nothing is picked", submitted.isEmpty())
        model.pickAll()
        assertEquals(setOf(0, 1, 2), picked())
    }

    @Test
    fun oneVersionIsEnough() {
        val versions = listOf(item("1080.mp4").copy(isSuggested = false), item("720.mp4"), item("480.mp4"))
        platform.answer = { Resolution.Items(versions, onlyOne = true) }
        assertEquals(setOf(1), (open() as PostState.Found).picked)
        model.pick(2, true)
        assertEquals(setOf(2), picked())
    }

    /** Its files have no address of their own, so the job gets the post and what to load from it. */
    @Test
    fun aChoiceFromAPostGoesIntoTheJob() {
        val post = link("https://bsky.app/profile/a/post/1")
        platform.answer = {
            Resolution.Items(
                listOf(
                    RemoteItem(post, "a.mp4", null, null, choice = "0/1080"),
                    RemoteItem(post, "a.m4a", null, null, choice = "0/sound")
                )
            )
        }
        open()
        model.start(isPrivate = false)
        shadowOf(context.mainLooper).idle()
        val jobs = submitted.single().second
        assertEquals(setOf(post.address), jobs.map { it.sourceLink }.toSet())
        assertEquals(
            listOf("0/1080", "0/sound"),
            jobs.map { DownloadOptions.fromJson(it.options)?.picked?.choice }
        )
    }

    @Test
    fun aSongIsConvertedAfterTheDownload() {
        val song = link("https://bsky.app/profile/a/post/1")
        platform.answer = {
            Resolution.Items(
                listOf(RemoteItem(song, "a.m4a", null, "audio/mp4", choice = "0/sound", savedAs = FileFormat.Mp3))
            )
        }
        open()
        model.start(isPrivate = true)
        shadowOf(context.mainLooper).idle()
        val download = submitted.single().second.single()
        assertEquals("0/sound", DownloadOptions.fromJson(download.options)?.picked?.choice)
        val conversion = checkNotNull(download.then)
        assertEquals(JobKind.Conversion, conversion.kind)
        assertEquals(FileFormat.M4a to FileFormat.Mp3, conversion.sourceFormat to conversion.targetFormat)
        assertEquals(ConversionOptions(), ConversionOptions.fromJson(conversion.options))
        assertTrue("A private download leaves no trace", conversion.isPrivate)
    }

    @Test
    fun whatIsPickedBecomesOneBatch() {
        platform.answer = {
            Resolution.Items(
                listOf(item("a/b.jpg", "https://cdn.example.org/1", 9_000), item(null, "http://cdn.example.org/2.mp4")),
                Post("Two things", "Ann", "CC BY 4.0")
            )
        }
        open()
        model.start(isPrivate = true)
        model.start(isPrivate = false)
        shadowOf(context.mainLooper).idle()
        val (title, jobs) = submitted.single()
        assertEquals("Two things", title)
        assertEquals("Two things", model.started.value)
        assertEquals(listOf("a_b.jpg", "2.mp4"), jobs.map { it.inputName })
        assertEquals(listOf("https://cdn.example.org/1", "http://cdn.example.org/2.mp4"), jobs.map { it.sourceLink })
        assertEquals(listOf(FileFormat.Jpeg, FileFormat.Mp4), jobs.map { it.targetFormat })
        assertEquals(listOf(9_000L, null), jobs.map { it.inputSize })
        assertTrue(jobs.all { it.isPrivate && it.kind == JobKind.Download })
        val ann = PickedFile("Ann", "CC BY 4.0")
        assertEquals(
            listOf(DownloadOptions(false, ann), DownloadOptions(true, ann)),
            jobs.map { DownloadOptions.fromJson(it.options) }
        )
        model.seen()
        assertNull(model.started.value)
    }

    @Test
    fun aRefusalIsShownAsItIs() {
        platform.answer = { Resolution.Refused(PostProblem.Busy, 2.minutes) }
        assertEquals(PostState.Refused(PostProblem.Busy, 2.minutes), open())
        platform.answer = { Resolution.NotHere }
        assertEquals(PostState.NotHere, open("https://bsky.app/profile/a/post/2"))
        platform.answer = { throw WebProblem(ErrorCode.RestrictedPlatform, "Leads to another site") }
        assertEquals(PostState.NoAnswer(ErrorCode.RestrictedPlatform), open("https://bsky.app/profile/a/post/3"))
    }

    @Test
    fun aLinkIsAskedOnceAndAgainOnRequest() {
        platform.answer = { throw WebProblem(ErrorCode.NoConnection, "Offline", canRetry = true) }
        assertEquals(PostState.NoAnswer(ErrorCode.NoConnection), open())
        open()
        assertEquals("The screen was only created again", 1, platform.questions.size)
        platform.answer = { Resolution.Items(listOf(item("a.jpg"))) }
        model.tryAgain()
        assertTrue(settled() is PostState.Found)
        assertEquals(listOf(false, false), platform.questions)
    }

    @Test
    fun withoutEncryptionTheUserIsAskedFirst() {
        platform.answer = { allowed ->
            if (!allowed) throw WebProblem(ErrorCode.InsecureLink, "Refused an address")
            Resolution.Items(listOf(item("a.mp3")))
        }
        assertEquals(PostState.AsksForHttp, open("http://bsky.app/profile/a/post/1"))
        model.acceptHttp()
        assertTrue(settled() is PostState.Found)
        // The yes was for that link only. And a bad certificate is nothing to say yes to.
        assertEquals(PostState.NoAnswer(ErrorCode.InsecureLink), open("https://bsky.app/profile/a/post/2"))
        assertEquals(listOf(false, true, false), platform.questions)
    }

    @Test
    fun aPictureThatWouldNeedHttpIsLeftOut() = runBlocking {
        assertNull(model.preview(link("http://cdn.example.org/a.jpg")))
        network.assertUnused()
    }
}

/** What a server sends as a preview is not to be trusted either. */
@RunWith(AndroidJUnit4::class)
class PreviewsTest {
    private fun png(width: Int, height: Int) = ByteArrayOutputStream().also {
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
    }.toByteArray()

    @Test
    fun aPictureIsMadeSmallWhileItIsRead() {
        assertEquals(500 to 250, decodePreview(png(1000, 500)).let { it.width to it.height })
        assertEquals(40 to 30, decodePreview(png(40, 30)).let { it.width to it.height })
    }

    @Test
    fun somethingElseIsNoPicture() {
        listOf(ByteArray(0), "<html>".encodeToByteArray(), png(400, 400).copyOf(60)).forEach {
            assertThrows(IOException::class.java) { decodePreview(it) }
        }
    }
}
