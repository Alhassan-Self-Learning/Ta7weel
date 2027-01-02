package com.ta7weel.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import com.ta7weel.core.designsystem.R
import com.ta7weel.core.designsystem.theme.Spacing

/** What a screen offers besides its buttons. Every item closes the menu. */
@Composable
fun MoreMenu(label: String, modifier: Modifier = Modifier, content: @Composable MoreMenuScope.() -> Unit) {
    var isOpen by remember { mutableStateOf(false) }
    val scope = remember { MoreMenuScope { isOpen = false } }
    Box(modifier) {
        RoundButton(R.drawable.ic_more, label, { isOpen = true })
        DropdownMenu(expanded = isOpen, onDismissRequest = { isOpen = false }) { scope.content() }
    }
}

class MoreMenuScope internal constructor(private val close: () -> Unit) {
    @Composable
    fun Title(text: String) = SectionTitle(text, Modifier.padding(horizontal = Spacing.m, vertical = Spacing.s))

    @Composable
    fun Item(text: String, onClick: () -> Unit, @DrawableRes icon: Int? = null, enabled: Boolean = true) =
        DropdownMenuItem(
            text = { Text(text) },
            onClick = {
                close()
                onClick()
            },
            leadingIcon = icon?.let { { ItemIcon(it) } },
            enabled = enabled
        )

    /** One of several, of which exactly one is chosen. */
    @Composable
    fun Choice(text: String, isChosen: Boolean, onClick: () -> Unit) = DropdownMenuItem(
        text = { Text(text) },
        onClick = {
            close()
            onClick()
        },
        modifier = Modifier.semantics {
            role = Role.RadioButton
            selected = isChosen
        },
        trailingIcon = if (isChosen) ({ ItemIcon(R.drawable.ic_check) }) else null
    )

    /** Something that is on or off. */
    @Composable
    fun Toggle(text: String, isOn: Boolean, onChange: (Boolean) -> Unit) = DropdownMenuItem(
        text = { Text(text) },
        onClick = {
            close()
            onChange(!isOn)
        },
        modifier = Modifier.semantics {
            role = Role.Switch
            toggleableState = ToggleableState(isOn)
        },
        trailingIcon = if (isOn) ({ ItemIcon(R.drawable.ic_check) }) else null
    )

    @Composable
    private fun ItemIcon(@DrawableRes icon: Int) =
        Icon(painterResource(icon), contentDescription = null, Modifier.size(20.dp))
}
