package com.ta7weel.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ta7weel.core.designsystem.R
import com.ta7weel.core.designsystem.theme.Spacing
import com.ta7weel.core.designsystem.theme.Ta7weelTheme

enum class FileKind(@param:DrawableRes val icon: Int) {
    Image(R.drawable.ic_image),
    Video(R.drawable.ic_video),
    Audio(R.drawable.ic_audio),
    Document(R.drawable.ic_document)
}

/**
 * A finished file. Its format is the green half of the capsule, because this is what it became.
 * [missing] replaces the detail when the file is no longer where Ta7weel saved it.
 */
@Composable
fun FileTile(
    name: String,
    format: String,
    detail: String,
    kind: FileKind,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    missing: String? = null
) {
    Surface(
        onClick = onClick,
        modifier = modifier.semantics { this.selected = selected },
        shape = MaterialTheme.shapes.large,
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(Modifier.padding(Spacing.s)) {
            FilePreview(kind, Modifier.fillMaxWidth().aspectRatio(1.35f)) {
                FormatTag(format, Modifier.align(Alignment.BottomStart).padding(Spacing.s))
            }
            FileNameText(
                name,
                MaterialTheme.typography.titleSmall,
                Modifier.fillMaxWidth().padding(top = Spacing.s, start = Spacing.xs, end = Spacing.xs)
            )
            Text(
                missing ?: detail,
                color = if (missing == null) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.error
                },
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = Spacing.xs)
            )
        }
    }
}

/** The place of a thumbnail. Later stages draw the real picture in it. */
@Composable
fun FilePreview(kind: FileKind, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit = {}) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
    ) {
        Box {
            Icon(painterResource(kind.icon), contentDescription = null, Modifier.align(Alignment.Center).size(40.dp))
            content()
        }
    }
}

@Composable
private fun FormatTag(format: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.clip(CircleShape),
        color = Ta7weelTheme.formatColors.target,
        contentColor = Ta7weelTheme.formatColors.onTarget
    ) {
        Text(
            format,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp)
        )
    }
}
