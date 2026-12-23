package com.ta7weel.core.designsystem.component

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.ta7weel.core.designsystem.theme.Sizes
import com.ta7weel.core.designsystem.theme.Spacing

/**
 * One file in a list to pick from. The whole row can be tapped, and TalkBack reads it as one choice.
 * With [onlyOne], picking a row is meant to let go of the others.
 */
@Composable
fun PickRow(
    title: String,
    detail: String,
    kind: FileKind,
    picked: Boolean,
    onPick: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    onlyOne: Boolean = false,
    /** A small picture of the file. Without it, the row shows what kind of file it is. */
    preview: ImageBitmap? = null
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val pick = if (onlyOne) {
        Modifier.selectable(picked, role = Role.RadioButton) { onPick(true) }
    } else {
        Modifier.toggleable(picked, role = Role.Checkbox, onValueChange = onPick)
    }
    Surface(modifier, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceBright) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(pick)
                .heightIn(min = Sizes.mainButton)
                .padding(Spacing.m),
            horizontalArrangement = Arrangement.spacedBy(Spacing.m),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilePreview(kind, Modifier.size(56.dp)) {
                if (preview != null) {
                    // The title next to it says what it is.
                    Image(preview, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
            }
            Column(Modifier.weight(1f)) {
                // Written by someone else, so it can be in the other language than the screen.
                Text(
                    isolateLatinEnding(title),
                    style = MaterialTheme.typography.titleSmall.copy(textDirection = TextDirection.Content),
                    textAlign = if (rtl) TextAlign.Right else TextAlign.Left,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                if (detail.isNotEmpty()) {
                    Text(
                        detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (onlyOne) RadioButton(picked, onClick = null) else Checkbox(picked, onCheckedChange = null)
        }
    }
}
