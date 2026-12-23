package com.ta7weel.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ta7weel.core.designsystem.theme.Sizes
import com.ta7weel.core.designsystem.theme.Spacing

/** The one thing a screen or sheet is for. */
@Composable
fun MainButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Button(onClick = onClick, modifier = modifier.heightIn(min = Sizes.mainButton), enabled = enabled) {
        Text(label, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    }
}

@Composable
fun QuietButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null) {
    FilledTonalButton(onClick = onClick, modifier = modifier.heightIn(min = Sizes.touch)) {
        if (icon != null) {
            Icon(painterResource(icon), contentDescription = null, Modifier.padding(end = Spacing.s).size(20.dp))
        }
        Text(label, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
    }
}

/** A button that is only an icon. [label] is what TalkBack says, so it can never be left out. */
@Composable
fun RoundButton(@DrawableRes icon: Int, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(onClick = onClick, modifier = modifier.size(Sizes.touch)) {
        Icon(painterResource(icon), contentDescription = label)
    }
}

/** An answer in a dialog. The ones of Android are too low to hit well. */
@Composable
fun DialogButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    TextButton(onClick = onClick, modifier = modifier.heightIn(min = Sizes.touch), enabled = enabled) {
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

/** A text button that lines up with the text above it. */
@Composable
internal fun InlineButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    TextButton(
        onClick = onClick,
        modifier = modifier.offset(x = -Spacing.m).heightIn(min = Sizes.touch),
        contentPadding = PaddingValues(horizontal = Spacing.m)
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}
