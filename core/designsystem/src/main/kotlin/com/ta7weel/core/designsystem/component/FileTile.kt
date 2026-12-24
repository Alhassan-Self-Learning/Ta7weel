package com.ta7weel.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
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
    missing: String? = null,
    picture: ImageBitmap? = null,
    /** While files are being ticked, whether this one is. Null at any other time. */
    ticked: Boolean? = null,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null
) {
    val marked = ticked ?: selected
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        color = if (marked) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            Modifier
                .combinedClickable(
                    role = if (ticked == null) null else Role.Checkbox,
                    onLongClickLabel = onLongClickLabel,
                    onLongClick = onLongClick,
                    onClick = onClick
                )
                .semantics {
                    // "Not selected" on every file would only make the list longer to listen to.
                    if (ticked !=
                        null
                    ) {
                        toggleableState = ToggleableState(ticked)
                    } else if (selected) {
                        this.selected = true
                    }
                }
                .padding(Spacing.s)
        ) {
            FilePreview(kind, Modifier.fillMaxWidth().aspectRatio(1.35f), picture) {
                FormatTag(format, Modifier.align(Alignment.BottomStart).padding(Spacing.s))
                if (ticked != null) Tick(ticked, Modifier.align(Alignment.TopEnd).padding(Spacing.s))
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

/** A thumbnail. Without a [picture] it shows what kind of file it is. */
@Composable
fun FilePreview(
    kind: FileKind,
    modifier: Modifier = Modifier,
    picture: ImageBitmap? = null,
    content: @Composable BoxScope.() -> Unit = {}
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
    ) {
        Box {
            if (picture == null) {
                Icon(
                    painterResource(kind.icon),
                    contentDescription = null,
                    Modifier.align(Alignment.Center).size(40.dp)
                )
            } else {
                // The name below says what it is.
                Image(picture, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            content()
        }
    }
}

@Composable
private fun Tick(ticked: Boolean, modifier: Modifier) {
    Surface(
        modifier = modifier.size(28.dp),
        shape = CircleShape,
        color = if (ticked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceBright,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        border = if (ticked) null else BorderStroke(2.dp, MaterialTheme.colorScheme.outline)
    ) {
        if (ticked) Icon(painterResource(R.drawable.ic_check), contentDescription = null, Modifier.padding(5.dp))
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
