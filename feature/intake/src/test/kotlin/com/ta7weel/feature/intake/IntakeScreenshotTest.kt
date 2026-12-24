package com.ta7weel.feature.intake

import androidx.compose.material3.Surface
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.ta7weel.core.designsystem.theme.Ta7weelTheme
import com.ta7weel.core.files.SafeName
import com.ta7weel.core.model.FileFormat
import com.ta7weel.source.api.Link
import com.ta7weel.source.api.LinkNames
import com.ta7weel.source.api.Platform
import com.ta7weel.testing.ScreenVariant
import com.ta7weel.testing.VariantRule
import com.ta7weel.testing.assertAccessible
import com.ta7weel.testing.assertLooksLike
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

/** Every message of the sheet. The choices for files are drawn in :feature:convert. */
@RunWith(ParameterizedRobolectricTestRunner::class)
class IntakeScreenshotTest(private val case: Case, private val variant: ScreenVariant) {
    enum class Case(val fileName: String, val state: IntakeState) {
        Reading("reading", IntakeState.Reading(50)),
        ALink("link", IntakeState.Download(link("https://files.example.org/clips/holiday%20in%20Salalah.mp4"), null)),
        FirstLink("link_first", IntakeState.Download(link("https://files.example.org/lecture.mp3"), null)),
        HttpLink("link_http", IntakeState.Download(link("http://files.example.org/lecture.mp3"), null)),
        LinkToConvert("link_convert", IntakeState.Download(link("https://files.example.org/IMG_2041.heic"), null)),
        LinkToText("link_text_only", IntakeState.Download(link("https://files.example.org/report.docx"), null)),
        SwitchedOff("switched_off", IntakeState.SwitchedOff(archive)),
        Unreadable("unreadable", IntakeState.Refused(IntakeProblem.UnreadableFiles, 1)),
        Unsupported("unsupported", IntakeState.Refused(IntakeProblem.UnsupportedFiles, 3)),
        Broken("broken_link", IntakeState.Refused(IntakeProblem.BrokenLink)),
        NoLink("no_link", IntakeState.Refused(IntakeProblem.NoLink)),
        Private("private_network", IntakeState.Refused(IntakeProblem.PrivateNetwork)),
        Nothing("nothing", IntakeState.Refused(IntakeProblem.NothingReceived))
    }

    @get:Rule(order = 0)
    val setUp = VariantRule(variant)

    @get:Rule(order = 1)
    val compose = createComposeRule()

    @Test
    fun looksRightAndIsAccessible() {
        compose.setContent {
            Ta7weelTheme {
                Surface {
                    IntakeSheet(
                        case.state,
                        onClose = {},
                        download = {
                            val name = SafeName.clean(LinkNames.of(it.link))
                            DownloadSheet(
                                name = name,
                                link = it.link,
                                showsRights =
                                    case == Case.FirstLink || case == Case.HttpLink,
                                onStart = { _, _ -> },
                                targets = when (case) {
                                    Case.LinkToConvert -> pictures
                                    Case.LinkToText -> listOf(FileFormat.Pdf, FileFormat.Txt, FileFormat.Html)
                                    else -> emptyList()
                                }
                            )
                        }
                    ) { _, _ -> error("No files here") }
                }
            }
        }
        compose.assertLooksLike("intake_${case.fileName}_${variant.suffix}")
        compose.assertAccessible()
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0} {1}")
        fun parameters() = Case.entries.flatMap { case -> ScreenVariant.entries.map { arrayOf(case, it) } }
    }
}

private val pictures = listOf(FileFormat.Jpeg, FileFormat.Png, FileFormat.WebP, FileFormat.Avif)
private val archive = Platform("archive", "Internet Archive", "أرشيف الإنترنت")

private fun link(address: String) = checkNotNull(Link.parse(address))
