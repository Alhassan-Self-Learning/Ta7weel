package com.ta7weel.feature.intake

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.material3.Surface
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.designsystem.theme.Ta7weelTheme
import com.ta7weel.source.api.Link
import com.ta7weel.source.api.LinkClassifier
import com.ta7weel.source.api.LinkRoute
import com.ta7weel.source.api.Platform
import com.ta7weel.testing.NoNetworkRule
import com.ta7weel.testing.ScreenVariant
import com.ta7weel.testing.VariantRule
import com.ta7weel.testing.assertAccessible
import com.ta7weel.testing.assertLooksLike
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters
import org.robolectric.Shadows.shadowOf

private fun platform(link: Link): Platform {
    val classifier = LinkClassifier.load(ApplicationProvider.getApplicationContext<Context>())
    return when (val route = classifier.classify(link)) {
        is LinkRoute.HandOff -> route.platform
        is LinkRoute.Open -> route.platform
        else -> error("${link.host} has no guide")
    }
}

private fun link(address: String) = checkNotNull(Link.parse(address))

/** The guides as they are in the app. The first one is also drawn in the dark and with large text. */
@RunWith(ParameterizedRobolectricTestRunner::class)
class HandOffScreenshotTest(private val case: Case, private val variant: ScreenVariant) {
    enum class Case(val host: String, val reason: HandOffReason = HandOffReason.NeverContacted) {
        YouTube("youtu.be", HandOffReason.NotAPost),
        TikTok("vm.tiktok.com", HandOffReason.PostRefused),
        Instagram("instagram.com", HandOffReason.NotAPost),
        Threads("threads.com"),
        Facebook("fb.watch"),
        Snapchat("snapchat.com"),
        X("x.com", HandOffReason.PostRefused),
        Reddit("redd.it"),
        Telegram("t.me"),
        WhatsApp("wa.me"),
        SoundCloud("soundcloud.com", HandOffReason.NotAPost)
    }

    @get:Rule(order = 0)
    val setUp = VariantRule(variant)

    @get:Rule(order = 1)
    val compose = createComposeRule()

    @Test
    fun looksRightAndIsAccessible() {
        val link = link("https://${case.host}/a")
        compose.setContent {
            Ta7weelTheme { Surface { HandOffSheet(platform(link), link, onClose = {}, reason = case.reason) } }
        }
        compose.assertLooksLike("handoff_${case.name.lowercase()}_${variant.suffix}")
        compose.assertAccessible()
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0} {1}")
        fun parameters() = Case.entries.flatMap { case ->
            val variants = if (case == Case.entries.first()) ScreenVariant.entries else ScreenVariant.oneTheme
            variants.map { arrayOf(case, it) }
        }
    }
}

/** Opening the official app is left to Android. Ta7weel itself contacts nothing. */
@RunWith(AndroidJUnit4::class)
class OpenOfficialAppTest {
    @get:Rule
    val network = NoNetworkRule()

    private val application = ApplicationProvider.getApplicationContext<Application>()
    private val video = link("https://vm.tiktok.com/abc/")
    private val guide = checkNotNull(platform(video).guide)

    /** Like a phone, Android then refuses to open what no app can open. */
    @Before
    fun checkForApps() = shadowOf(application).checkActivities(true)

    private fun install(app: String) {
        val activity = ComponentName(app, "Main")
        val filter = IntentFilter(Intent.ACTION_VIEW).apply {
            addCategory(Intent.CATEGORY_DEFAULT)
            addDataScheme("https")
        }
        shadowOf(application.packageManager).run {
            addActivityIfNotPresent(activity)
            addIntentFilterForActivity(activity, filter)
        }
    }

    private fun opened(): Intent? {
        openOfficialApp(application, guide, video)
        return shadowOf(application).nextStartedActivity
    }

    @Test
    fun theOfficialAppComesFirstAndThenTheBrowser() {
        assertNull("A phone without a browser", opened())
        install("org.example.browser")
        assertEquals(null to video.address, opened()?.let { it.`package` to it.dataString })
        install(guide.apps.last())
        assertEquals(guide.apps.last(), opened()?.`package`)
        install(guide.apps.first())
        assertEquals(guide.apps.first(), opened()?.`package`)
    }
}
