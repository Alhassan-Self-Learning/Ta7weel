package com.ta7weel.feature.intake

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.files.InputReader
import com.ta7weel.core.model.FileFormat
import com.ta7weel.feature.intake.browser.PageFind
import com.ta7weel.source.api.Link
import com.ta7weel.source.api.LinkClassifier
import com.ta7weel.testing.NoNetworkRule
import java.io.File
import java.io.FileNotFoundException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

/** Another app. The name of a file says what is in it. */
class OtherApp : ContentProvider() {
    private val contents = mapOf(
        "png" to byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A),
        "pdf" to "%PDF-1.7".encodeToByteArray(),
        "apk" to byteArrayOf(0, 1, 2, 3)
    )

    override fun onCreate() = true

    override fun getType(uri: Uri): String? = null

    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor =
        MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME)).apply { addRow(arrayOf(uri.lastPathSegment)) }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val content = contents[uri.lastPathSegment?.substringAfterLast('.')] ?: throw FileNotFoundException()
        val file = File.createTempFile("shared", null).apply { writeBytes(content) }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun insert(uri: Uri, values: ContentValues?) = null

    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0

    override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<out String>?) = 0
}

/** Runs with the real reader and the real list of platforms. Any connection fails the test. */
@RunWith(AndroidJUnit4::class)
class IntakeViewModelTest {
    @get:Rule
    val network = NoNetworkRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val bluesky = FakePlatform()

    private fun model(platform: FakePlatform = bluesky, isOff: Boolean = false) =
        platform.sources(context, isOff).let { sources ->
            IntakeViewModel(InputReader(context), { LinkClassifier.load(context) }, { sources })
        }

    private var model = model()

    @Before
    fun installOtherApp() {
        Robolectric.buildContentProvider(OtherApp::class.java).create("org.example")
    }

    private fun open(incoming: Incoming): IntakeState = runBlocking {
        model.open(incoming)
        withTimeout(10_000) {
            while (model.state.value is IntakeState.Reading) {
                shadowOf(context.mainLooper).idle()
                Thread.sleep(2)
            }
        }
        model.state.first()
    }

    private fun files(vararg names: String) = open(Incoming.Files(names.map { Uri.parse("content://org.example/$it") }))

    private fun text(text: String) = open(Incoming.Text(text))

    @Test
    fun keepsUsableFilesInTheirOrder() {
        val names = Array(50) { "photo-$it.png" }
        val state = files(*names) as IntakeState.Files
        assertEquals(names.toList(), state.files.map { it.name })
        assertTrue(state.files.all { it.format == FileFormat.Png })
        assertEquals(0, state.leftOut)
    }

    @Test
    fun leavesOutWhatItCannotUseAndSaysHowMany() {
        val state = files("a.pdf", "b.apk", "gone.xyz", "c.png") as IntakeState.Files
        assertEquals(listOf("a.pdf", "c.png"), state.files.map { it.name })
        assertEquals(2, state.leftOut)
    }

    @Test
    fun saysWhyNoFileCanBeUsed() {
        assertEquals(IntakeState.Refused(IntakeProblem.UnsupportedFiles, 1), files("a.apk"))
        assertEquals(IntakeState.Refused(IntakeProblem.UnreadableFiles, 2), files("gone.x", "gone.y"))
        assertEquals(IntakeState.Refused(IntakeProblem.UnsupportedFiles, 2), files("a.apk", "gone.x"))
        assertEquals(IntakeState.Refused(IntakeProblem.NothingReceived), open(Incoming.Nothing))
    }

    @Test
    fun refusesTa7weelsOwnFiles() {
        val private = File(context.filesDir, "a.png").apply { writeBytes(byteArrayOf(1)) }
        val own = listOf(Uri.fromFile(private), Uri.parse("content://${context.packageName}.files/a.png"))
        assertEquals(IntakeState.Refused(IntakeProblem.UnreadableFiles, 2), open(Incoming.Files(own)))
    }

    /** What the browser found was judged there, and nothing is asked for again. */
    @Test
    fun showsWhatTheBrowserFound() {
        val link = checkNotNull(Link.parse("https://videos.example.org/film.mp4"))
        val finds = listOf(PageFind.Media(link, isStream = false))
        assertEquals(IntakeState.Page("A film", finds), open(Incoming.Page("A film", finds)))
    }

    /** The promise of the plan: a link to one of these sites makes no request at all. */
    @Test
    fun aRestrictedLinkIsNeverContacted() {
        mapOf(
            "https://www.youtube.com/watch?v=abc" to "youtube",
            "https://youtu.be/abc" to "youtube",
            "https://vm.tiktok.com/abc/" to "tiktok",
            "https://www.instagram.com/reel/abc/" to "instagram",
            "https://www.threads.com/@user/post/abc" to "threads",
            "https://www.facebook.com/share/v/abc/" to "facebook",
            "https://fb.watch/abc/" to "facebook",
            "https://t.snapchat.com/abc" to "snapchat",
            "https://x.com/user/status/1" to "x",
            "https://t.co/abc" to "x",
            "https://www.reddit.com/r/a/s/abc" to "reddit",
            "https://v.redd.it/abc" to "reddit",
            "https://t.me/channel/1" to "telegram",
            "https://wa.me/123" to "whatsapp"
        ).forEach { (link, platform) ->
            val state = text("Watch this $link!") as IntakeState.HandOff
            assertEquals(link to platform, state.link.address to state.platform.id)
            assertNotNull("The way to do it", state.platform.guide)
            network.assertUnused()
        }
    }

    /** Only a single post can be looked at. For a channel the guide is all there is. */
    @Test
    fun aPostOfAnOpenPlatformCanBeDownloadedAndItsOtherPagesNot() {
        model = model(FakePlatform("x"))
        val post = text("https://x.com/user/post/1") as IntakeState.Download
        assertEquals("x", post.platform?.id)
        val profile = text("https://x.com/user") as IntakeState.HandOff
        assertEquals("x" to HandOffReason.NotAPost, profile.platform.id to profile.reason)
        val other = text("https://www.facebook.com/user/post/1") as IntakeState.HandOff
        assertEquals(HandOffReason.NeverContacted, other.reason)
        network.assertUnused()
    }

    @Test
    fun noOtherLinkIsContactedEither() {
        val direct = text("The file: https://example.org/a.mp4.") as IntakeState.Download
        assertEquals("https://example.org/a.mp4" to null, direct.link.address to direct.platform)
        assertEquals("bluesky", (text("https://bsky.app/profile/a/post/b") as IntakeState.Download).platform?.id)
        assertNull((text("https://bsky.app/profile/a") as IntakeState.Download).platform)
        assertTrue(bluesky.questions.isEmpty())
        assertEquals(IntakeState.Refused(IntakeProblem.PrivateNetwork), text("http://192.168.1.1/admin"))
        assertEquals(IntakeState.Refused(IntakeProblem.BrokenLink), text("https://exam"))
        assertEquals(IntakeState.Refused(IntakeProblem.NoLink), text("Good morning"))
        network.assertUnused()
    }

    @Test
    fun aPlatformThatIsSwitchedOffGetsAMessage() {
        model = model(isOff = true)
        listOf("https://bsky.app/profile/a/post/b", "https://bsky.app/profile/a").forEach {
            assertEquals(it, "bluesky", (text(it) as IntakeState.SwitchedOff).platform.id)
        }
        assertTrue(bluesky.questions.isEmpty())
        network.assertUnused()
    }

    @Test
    fun theLastThingOpenedWins() {
        model.open(Incoming.Files(List(50) { Uri.parse("content://org.example/$it.png") }))
        assertEquals(IntakeState.Refused(IntakeProblem.NoLink), text("Good morning"))
        model.openOnce { error("The screen was only created again") }
    }
}
