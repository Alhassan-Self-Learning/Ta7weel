package com.ta7weel.core.designsystem.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import com.ta7weel.core.designsystem.R

/** Something in a list that opens with a tap. [ticked] is null, except while several are being chosen. */
@Composable
internal fun Modifier.tickable(
    ticked: Boolean?,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    onLongClickLabel: String?
): Modifier = combinedClickable(
    role = if (ticked == null) null else Role.Checkbox,
    onLongClickLabel = onLongClickLabel,
    onLongClick = onLongClick,
    onClick = onClick
).semantics {
    // "Not selected" on every entry would only make the list longer to listen to.
    if (ticked != null) {
        toggleableState = ToggleableState(ticked)
    } else if (selected) {
        this.selected = true
    }
}

@Composable
internal fun Tick(ticked: Boolean, modifier: Modifier = Modifier) {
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
