package com.ta7weel.feature.settings

import android.content.res.AssetManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import com.ta7weel.core.designsystem.component.ScreenLayout
import com.ta7weel.core.designsystem.theme.Sizes
import com.ta7weel.core.designsystem.theme.Spacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One heading, paragraph or point of the privacy page. */
@Immutable
internal data class PrivacyPart(val kind: Kind, val text: String) {
    enum class Kind { Heading, Paragraph, Point }
}

/**
 * The privacy page, which is `docs/privacy` in the repository. The public page and the app therefore always say the
 * same. Of Markdown, it may use headings, points and bold words.
 */
internal object PrivacyPage {
    fun read(assets: AssetManager, language: String): List<PrivacyPart> {
        val file = if (language == "ar") "privacy-ar.md" else "privacy-en.md"
        // The title is on the screen already.
        return assets.open(file).bufferedReader().use { it.readLines() }
            .filter { it.isNotBlank() && !it.startsWith("# ") }
            .map(::part)
    }

    private fun part(line: String) = when {
        line.startsWith(HEADING) -> PrivacyPart(PrivacyPart.Kind.Heading, line.removePrefix(HEADING))
        line.startsWith(POINT) -> PrivacyPart(PrivacyPart.Kind.Point, line.removePrefix(POINT))
        else -> PrivacyPart(PrivacyPart.Kind.Paragraph, line)
    }

    /** Every second piece between the marks for bold is bold. */
    fun styled(text: String): AnnotatedString = buildAnnotatedString {
        text.split("**").forEachIndexed { index, piece ->
            if (index % 2 == 1) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(piece) } else append(piece)
        }
    }

    private const val HEADING = "## "
    private const val POINT = "- "
}

@Composable
fun PrivacyRoute(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val assets = LocalContext.current.assets
    val language = LocalConfiguration.current.locales[0].language
    val parts by produceState(emptyList<PrivacyPart>(), assets, language) {
        value = withContext(Dispatchers.IO) { PrivacyPage.read(assets, language) }
    }
    PrivacyScreen(parts, onBack, modifier)
}

@Composable
internal fun PrivacyScreen(parts: List<PrivacyPart>, onBack: () -> Unit, modifier: Modifier = Modifier) {
    ScreenLayout(stringResource(R.string.settings_privacy), modifier, onBack = onBack) {
        LazyColumn(
            modifier = Modifier.align(Alignment.CenterHorizontally).widthIn(max = Sizes.readableWidth).fillMaxWidth(),
            contentPadding = PaddingValues(
                start = Spacing.screen,
                end = Spacing.screen,
                top = Spacing.s,
                bottom = Spacing.xl
            ),
            verticalArrangement = Arrangement.spacedBy(Spacing.m)
        ) {
            items(parts) { Part(it) }
        }
    }
}

@Composable
private fun Part(part: PrivacyPart) {
    val text = PrivacyPage.styled(part.text)
    when (part.kind) {
        PrivacyPart.Kind.Heading -> Text(
            text,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = Spacing.m).semantics { heading() }
        )

        PrivacyPart.Kind.Paragraph -> Text(text, style = MaterialTheme.typography.bodyLarge)

        PrivacyPart.Kind.Point -> Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Text("•", style = MaterialTheme.typography.bodyLarge)
            Text(text, style = MaterialTheme.typography.bodyLarge)
        }
    }
}
