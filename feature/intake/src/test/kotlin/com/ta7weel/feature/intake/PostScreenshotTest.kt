package com.ta7weel.feature.intake

import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.ta7weel.core.designsystem.theme.Ta7weelTheme
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.source.api.Link
import com.ta7weel.source.api.Post
import com.ta7weel.source.api.PostProblem
import com.ta7weel.source.api.RemoteItem
import com.ta7weel.testing.PictureSamples
import com.ta7weel.testing.ScreenVariant
import com.ta7weel.testing.VariantRule
import com.ta7weel.testing.assertAccessible
import com.ta7weel.testing.assertLooksLike
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters
import org.robolectric.RuntimeEnvironment

/** The media picker, and every reason why there is nothing to pick. */
@RunWith(ParameterizedRobolectricTestRunner::class)
internal class PostScreenshotTest(private val case: Case, private val variant: ScreenVariant) {
    enum class Case(val fileName: String, val platform: Names, val state: (arabic: Boolean) -> PostState) {
        Several("several", mastodon, ::several),
        Song("song", soundCloud, ::song),
        Versions("versions", peerTube, ::versions),
        LongList("long_list", podcast, ::longList),
        Insecure("http_item", podcast, { insecure }),
        Looking("looking", archive, { PostState.Looking }),
        Gone("gone", mastodon, { refused(PostProblem.Gone) }),
        Private("private", bluesky, { refused(PostProblem.Private) }),
        DownloadsOff("downloads_off", peerTube, { refused(PostProblem.DownloadsOff) }),
        NoMedia("no_media", bluesky, { refused(PostProblem.NoMedia) }),
        Busy("busy", bluesky, { refused(PostProblem.Busy, 3.minutes) }),
        BusyForHours("busy_hours", bluesky, { refused(PostProblem.Busy, 11.hours) }),
        BusyForAWhile("busy_unknown", commons, { refused(PostProblem.Busy) }),
        Live("live", peerTube, { refused(PostProblem.Live) }),
        NeedsPage("needs_page", peerTube, { refused(PostProblem.NeedsPage) }),
        AsksForHttp("asks_http", podcast, { PostState.AsksForHttp }),
        NoAnswer("no_answer", archive, { PostState.NoAnswer(ErrorCode.ServerProblem) }),
        Elsewhere("elsewhere", podcast, { PostState.NoAnswer(ErrorCode.RestrictedPlatform) }),
        OwnApp("own_app", youTube, { refused(PostProblem.Private) }),
        Protected("protected", youTube, { refused(PostProblem.Protected) }),
        OtherCountry("country", youTube, { refused(PostProblem.OtherCountry) }),
        NotUnderstood("not_understood", youTube, { refused(PostProblem.NotUnderstood) }),
        OtherPhone("other_phone", youTube, { refused(PostProblem.OtherPhone) })
    }

    @get:Rule(order = 0)
    val setUp = VariantRule(variant)

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private class NoActions(private val picture: ImageBitmap, override val showsRights: Boolean) : PostActions {
        override fun pick(index: Int, isPicked: Boolean) = Unit

        override fun pickAll() = Unit

        override fun pickNone() = Unit

        override fun start(isPrivate: Boolean) = Unit

        override fun tryAgain() = Unit

        override fun acceptHttp() = Unit

        override suspend fun preview(link: Link) = picture
    }

    @Test
    fun looksRightAndIsAccessible() {
        val picture = PictureSamples(RuntimeEnvironment.getApplication()).reference().asImageBitmap()
        val actions = NoActions(picture, showsRights = case == Case.Versions)
        val ownApp: (() -> Unit)? = if (case.platform == youTube) ({}) else null
        compose.setContent {
            val arabic = LocalConfiguration.current.locales[0].language == "ar"
            Ta7weelTheme {
                Surface {
                    PostSheet(
                        case.state(arabic),
                        case.platform.run {
                            if (arabic) second else first
                        },
                        actions,
                        {},
                        onOwnApp = ownApp
                    )
                }
            }
        }
        compose.assertLooksLike("post_${case.fileName}_${variant.suffix}")
        compose.assertAccessible()
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0} {1}")
        fun parameters() = Case.entries.flatMap { case -> ScreenVariant.entries.map { arrayOf(case, it) } }
    }
}

private typealias Names = Pair<String, String>

private val mastodon = "Mastodon" to "ماستودون"
private val peerTube = "PeerTube" to "بيرتيوب"
private val bluesky = "Bluesky" to "بلوسكاي"
private val archive = "Internet Archive" to "أرشيف الإنترنت"
private val commons = "Wikimedia Commons" to "ويكيميديا كومنز"
private val soundCloud = "SoundCloud" to "ساوند كلاود"
private val youTube = "YouTube" to "يوتيوب"
private val podcast = "Podcast feeds" to "خلاصات البودكاست"

private fun item(name: String, label: String?, size: Long? = null, preview: Boolean = false, http: Boolean = false) =
    checkNotNull(Link.parse("${if (http) "http" else "https"}://cdn.example.org/${name.hashCode()}")).let {
        RemoteItem(it, name, size, null, label, it.takeIf { preview })
    }

private fun refused(problem: PostProblem, wait: Duration? = null) = PostState.Refused(problem, wait)

private fun several(arabic: Boolean): PostState = if (arabic) {
    PostState.Found(
        Post("غروب اليوم في مطرح، مع القوارب", "سلمى (@salma@mastodon.social)", licence = null),
        listOf(
            item("سلمى - غروب 1.jpg", "الميناء عند الغروب، وأمامه ثلاثة قوارب صغيرة", preview = true),
            item("سلمى - غروب 2.jpg", null, preview = true),
            item("سلمى - غروب 3.mp4", "قارب يعود إلى الميناء")
        ),
        onlyOne = false,
        picked = setOf(0, 2)
    )
} else {
    PostState.Found(
        Post("Sunset in Mutrah today, with the boats", "Salma (@salma@mastodon.social)", licence = null),
        listOf(
            item("Salma - Sunset 1.jpg", "The harbour at sunset, with three small boats in front", preview = true),
            item("Salma - Sunset 2.jpg", null, preview = true),
            item("Salma - Sunset 3.mp4", "A boat comes back to the harbour")
        ),
        onlyOne = false,
        picked = setOf(0, 2)
    )
}

private fun versions(arabic: Boolean): PostState = PostState.Found(
    Post(if (arabic) "كيف يعمل بيرتيوب؟" else "What is PeerTube?", "Framasoft", "Attribution - Share Alike"),
    listOf(
        item("a.mp4", "1080p", 412_000_000),
        item("b.mp4", "720p", 198_000_000),
        item("c.mp4", "360p", 61_000_000),
        item("d.m4a", "Audio only", 9_400_000)
    ),
    onlyOne = true,
    picked = setOf(1)
)

/** The site keeps it in another format, and the row says what the user gets. */
private fun song(arabic: Boolean): PostState = PostState.Found(
    Post(if (arabic) "ليل مسقط" else "Night in Muscat", if (arabic) "سلمى" else "Salma", "all-rights-reserved"),
    listOf(
        item(if (arabic) "ليل مسقط.m4a" else "Night in Muscat.m4a", null, preview = true).copy(savedAs = FileFormat.Mp3)
    ),
    onlyOne = false,
    picked = setOf(0)
)

private fun longList(arabic: Boolean): PostState = PostState.Found(
    Post(if (arabic) "أصوات" else "Voices", "Radio Example", "CC BY 4.0", hasMore = true),
    List(300) { item("Episode $it.mp3", if (arabic) "الحلقة ${300 - it}" else "Episode ${300 - it}", 24_000_000) },
    onlyOne = false,
    picked = emptySet()
)

private val insecure = PostState.Found(
    Post("Voices", "Radio Example", "CC BY 4.0"),
    listOf(item("Episode 1.mp3", "Episode 1", 24_000_000, http = true)),
    onlyOne = false,
    picked = setOf(0)
)
