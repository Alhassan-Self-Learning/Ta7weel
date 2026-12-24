package com.ta7weel.feature.intake

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import com.ta7weel.core.designsystem.R as DesignR
import com.ta7weel.core.designsystem.component.MainButton
import com.ta7weel.core.designsystem.component.Notice
import com.ta7weel.core.designsystem.component.QuietButton
import com.ta7weel.core.designsystem.component.SheetLayout
import com.ta7weel.core.designsystem.component.StepList
import com.ta7weel.core.designsystem.format.rememberValueFormatter
import com.ta7weel.core.designsystem.theme.Spacing
import com.ta7weel.source.api.HandOffGuide
import com.ta7weel.source.api.Link
import com.ta7weel.source.api.Platform

/** How to save something with the platform's own app. Nothing here contacts the platform. */
@Composable
internal fun HandOffSheet(
    platform: Platform,
    link: Link,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    reason: HandOffReason = HandOffReason.NeverContacted
) {
    val language = language()
    val name = platform.name(language)
    val guide = checkNotNull(platform.guide) { "${platform.id} has no guide" }
    val context = LocalContext.current
    SheetLayout(
        title = stringResource(R.string.intake_handoff_title, name),
        supporting = stringResource(reason.text, name),
        modifier = modifier,
        action = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                val open = stringResource(R.string.intake_handoff_open, name)
                MainButton(open, { openOfficialApp(context, guide, link) }, Modifier.fillMaxWidth())
                QuietButton(stringResource(R.string.intake_close), onClose, Modifier.fillMaxWidth())
            }
        }
    ) {
        StepList(guide.steps(language))
        Notice(guide.note(language), DesignR.drawable.ic_info)
        Text(
            stringResource(R.string.intake_handoff_date, rememberValueFormatter().date(guide.checkedOn), name),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private val HandOffReason.text: Int
    get() = when (this) {
        HandOffReason.NeverContacted -> R.string.intake_handoff_body
        HandOffReason.NotAPost -> R.string.intake_handoff_body_posts
        HandOffReason.PostRefused -> R.string.intake_handoff_body_refused
    }

/** The official app when it is there, and otherwise whatever opens links on this phone. */
internal fun openOfficialApp(context: Context, guide: HandOffGuide, link: Link) {
    val view = Intent(Intent.ACTION_VIEW, link.address.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val attempts = guide.apps.map { Intent(view).setPackage(it) } + view
    // Android does not tell which apps there are, so the only way to know is to try.
    for (attempt in attempts) {
        if (start(context, attempt)) return
    }
}

private fun start(context: Context, intent: Intent): Boolean = try {
    context.startActivity(intent)
    true
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    // An app can keep the screen to itself.
    false
}
