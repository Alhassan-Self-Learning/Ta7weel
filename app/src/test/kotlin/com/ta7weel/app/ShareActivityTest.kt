package com.ta7weel.app

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.database.HistoryDatabase
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.JobKind
import com.ta7weel.engine.api.DownloadOptions
import com.ta7weel.feature.convert.R as ConvertR
import com.ta7weel.feature.intake.usableTypes
import com.ta7weel.testing.NoNetworkRule
import com.ta7weel.testing.ScreenVariant
import com.ta7weel.testing.VariantRule
import com.ta7weel.testing.assertAccessible
import com.ta7weel.testing.assertScreenLooksLike
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters
import org.robolectric.shadows.ShadowToast

private val application: Application get() = ApplicationProvider.getApplicationContext()

private fun share(change: Intent.() -> Unit) = Intent(application, ShareActivity::class.java)
    .setAction(Intent.ACTION_SEND)
    .apply(change)

private fun shareFiles(files: List<Uri>) = share {
    action = Intent.ACTION_SEND_MULTIPLE
    putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(files))
}

/** The whole way from another app's intent to the sheet, with the real app behind it. */
@RunWith(AndroidJUnit4::class)
class ShareActivityTest {
    @get:Rule(order = 0)
    val setUp = VariantRule(ScreenVariant.English)

    @get:Rule(order = 1)
    val network = NoNetworkRule()

    @get:Rule(order = 2)
    val compose = createEmptyComposeRule()

    private lateinit var sheet: ActivityScenario<ShareActivity>

    private fun open(intent: Intent) {
        sheet = ActivityScenario.launch(intent)
    }

    private fun waitUntilClosed() {
        var finishing = false
        compose.waitUntil(10_000) {
            sheet.onActivity { finishing = it.isFinishing }
            finishing
        }
    }

    @After
    fun close() = sheet.close()

    @Test
    fun convertingStartsAJobForEachFileAndClosesTheSheet() {
        SharingApp.install()
        open(shareFiles(SharingApp.photos))
        compose.awaitText("3 photos").assertIsDisplayed()
        compose.awaitText("Convert").performSemanticsAction(SemanticsActions.OnClick)
        waitUntilClosed()
        assertEquals("Started: 3 photos. Open Ta7weel to follow it.", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun aRestrictedLinkShowsTheWayAndContactsNothing() {
        open(share { putExtra(Intent.EXTRA_TEXT, "Watch this! https://youtu.be/abc?si=1") })
        compose.awaitText("Save it in YouTube first").assertIsDisplayed()
        network.assertUnused()
    }

    /** With the whole app behind it, so anything that connects on its own would be caught as well. */
    @Test
    fun noRestrictedPlatformIsEverContacted() {
        mapOf(
            // Posts on these five are downloaded, see decisions 0022 and 0023. Everything else there is left alone.
            "https://www.youtube.com/@channel" to "YouTube",
            "https://www.tiktok.com/@user" to "TikTok",
            "https://www.instagram.com/stories/user/123456/" to "Instagram",
            "https://x.com/user" to "X",
            "https://soundcloud.com/user/sets/album" to "SoundCloud",
            "https://www.threads.com/@user/post/abc" to "Threads",
            "https://www.facebook.com/share/v/abc/" to "Facebook",
            "https://t.snapchat.com/abc" to "Snapchat",
            "https://www.reddit.com/r/a/s/abc" to "Reddit",
            "https://t.me/channel/1" to "Telegram",
            "https://wa.me/123" to "WhatsApp"
        ).forEach { (link, name) ->
            open(share { putExtra(Intent.EXTRA_TEXT, link) })
            compose.awaitText("Save it in $name first").assertIsDisplayed()
            compose.onNodeWithText("Open $name").assertIsDisplayed()
            compose.waitForIdle()
            network.assertUnused()
            sheet.close()
        }
    }

    /** There is no Python on this computer, so this only shows that these links find their way to it. */
    @Test
    fun aPostOnOneOfTheFiveIsGivenToYtDlp() {
        listOf(
            "https://youtu.be/jNQXAC9IVRw?si=abc",
            "https://vm.tiktok.com/ZMabc123/",
            "https://www.instagram.com/reel/BQ0eAlwhDrw/?igsh=abc",
            "https://x.com/user/status/1234567890123456789?s=20",
            "https://on.soundcloud.com/AbC123xyz"
        ).forEach { link ->
            open(share { putExtra(Intent.EXTRA_TEXT, link) })
            compose.awaitText("This does not work on your phone").assertIsDisplayed()
            network.assertUnused()
            sheet.close()
        }
    }

    /** Nothing is sent before the user says so, and then only the job system does it. */
    @Test
    fun aLinkToAFileBecomesADownload() {
        open(share { putExtra(Intent.EXTRA_TEXT, "Here: https://files.example.org/a/lecture%201.mp4") })
        compose.awaitText("From \u2068files.example.org\u2069").assertIsDisplayed()
        network.assertUnused()
        compose.onNodeWithText("Private download").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Download").performSemanticsAction(SemanticsActions.OnClick)
        waitUntilClosed()
        assertEquals("Started: lecture 1.mp4. Open Ta7weel to follow it.", ShadowToast.getTextOfLatestToast())
        val database = HistoryDatabase.open(application)
        val job = runBlocking { database.jobs().observeAll().first() }.single()
        database.close()
        assertEquals("https://files.example.org/a/lecture%201.mp4", job.sourceLink)
        assertEquals(JobKind.Download to true, job.kind to job.isPrivate)
        assertEquals(DownloadOptions(allowHttp = false), DownloadOptions.fromJson(job.options))
    }

    @Test
    fun aLinkWithoutEncryptionNeedsAnExtraYes() {
        open(share { putExtra(Intent.EXTRA_TEXT, "http://files.example.org/a.mp3") })
        compose.awaitText("Download anyway").assertIsDisplayed()
        compose.onNodeWithText("This link is not encrypted.", substring = true).assertExists()
    }

    @Test
    fun aBrokenLinkGetsAClearMessage() {
        open(share { putExtra(Intent.EXTRA_TEXT, "https://exam") })
        compose.awaitText("This link is not complete").assertIsDisplayed()
    }

    @Test
    fun strangeIntentsNeverCrashIt() {
        val strange: List<Intent.() -> Unit> = listOf(
            {},
            { action = null },
            { action = "org.example.OTHER" },
            { putExtra(Intent.EXTRA_STREAM, Bundle()) },
            { putExtra(Intent.EXTRA_TEXT, longArrayOf(1)) },
            { putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf<Uri?>(null)) }
        )
        strange.forEach {
            open(share(it))
            compose.awaitText("Nothing arrived").assertIsDisplayed()
            sheet.close()
        }
        val own = Uri.fromFile(application.getDatabasePath("history.db"))
        open(share { putExtra(Intent.EXTRA_STREAM, own) })
        compose.awaitText("The file could not be opened").assertIsDisplayed()
    }
}

/** What Android reads from the manifest to decide where Ta7weel appears. */
@RunWith(AndroidJUnit4::class)
class ShareMenuTest {
    private fun appearsFor(action: String, type: String?, address: Uri? = null): Boolean {
        val intent = Intent(action).addCategory(Intent.CATEGORY_DEFAULT).setDataAndType(address, type)
        return application.packageManager.queryIntentActivities(intent, 0).isNotEmpty()
    }

    private val file = Uri.parse("content://org.example/1")
    private val sharing = listOf(Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE)

    @Test
    fun appearsForEverythingItCanUse() {
        val types = usableTypes + FileFormat.entries.map { it.mimeType } +
            // As WhatsApp and Telegram send them, and as Android describes a mixed selection.
            listOf("audio/ogg; codecs=opus", "video/x-m4v", "image/heif", "*/*")
        types.forEach { type ->
            sharing.forEach { assertTrue("$it $type", appearsFor(it, type)) }
            assertTrue("Open $type", appearsFor(Intent.ACTION_VIEW, type, file))
        }
    }

    @Test
    fun staysAwayFromWhatItCannotUse() {
        listOf(
            "application/vnd.android.package-archive", "application/zip", "application/x-rar-compressed",
            "application/octet-stream", "application/json", "application/epub+zip", "application/x-bittorrent",
            "text/x-vcard", "text/vcard", "text/calendar", "text/x-python", "font/ttf", "model/gltf-binary",
            "message/rfc822"
        ).forEach { type ->
            sharing.forEach { assertTrue("$it $type", !appearsFor(it, type)) }
            assertTrue("Open $type", !appearsFor(Intent.ACTION_VIEW, type, file))
        }
    }

    @Test
    fun neverClaimsWebLinks() {
        val links = listOf("https://example.org/a.mp4", "http://example.org/a.mp4", "https://youtu.be/abc")
        links.map(Uri::parse).forEach {
            assertTrue("$it", !appearsFor(Intent.ACTION_VIEW, null, it))
            assertTrue("$it as a video", !appearsFor(Intent.ACTION_VIEW, "video/mp4", it))
        }
    }

    /** Everything else has to be out of reach of other apps. */
    @Test
    fun onlyTheLauncherAndTheShareSheetAreOpenToOtherApps() {
        val flags = android.content.pm.PackageManager.GET_ACTIVITIES
        val activities = application.packageManager.getPackageInfo(application.packageName, flags).activities.orEmpty()
        val open = activities.filter { it.exported && it.permission == null && it.name.startsWith("com.ta7weel") }
        assertEquals(setOf("MainActivity", "ShareActivity"), open.map { it.name.substringAfterLast('.') }.toSet())
        assertNull(activities.find { it.name.endsWith("ShareActivity") }?.taskAffinity)
    }
}

/** The sheet over another app. */
@RunWith(ParameterizedRobolectricTestRunner::class)
class ShareSheetScreenshotTest(private val variant: ScreenVariant) {
    @get:Rule(order = 0)
    val setUp = VariantRule(variant)

    @get:Rule(order = 1)
    val compose = createEmptyComposeRule()

    @Test
    fun looksRightAndIsAccessible() {
        SharingApp.install()
        ActivityScenario.launch<ShareActivity>(shareFiles(SharingApp.photos)).use { scenario ->
            var ready = ""
            scenario.onActivity { ready = it.getString(ConvertR.string.convert_to) }
            compose.awaitText(ready)
            compose.waitForIdle()
            compose.assertScreenLooksLike("share_phone_${variant.suffix}")
            compose.assertAccessible()
        }
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun parameters() = ScreenVariant.entries.map { arrayOf(it) }
    }
}
