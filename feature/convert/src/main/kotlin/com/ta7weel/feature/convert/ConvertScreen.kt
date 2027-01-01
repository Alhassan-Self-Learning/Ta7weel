package com.ta7weel.feature.convert

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import com.ta7weel.core.designsystem.R as DesignR
import com.ta7weel.core.designsystem.component.ErrorState
import com.ta7weel.core.designsystem.component.FormatCapsule
import com.ta7weel.core.designsystem.component.LoadingState
import com.ta7weel.core.designsystem.component.Notice
import com.ta7weel.core.designsystem.component.QuietButton
import com.ta7weel.core.designsystem.component.ScreenLayout
import com.ta7weel.core.designsystem.component.SectionTitle
import com.ta7weel.core.designsystem.component.SourcePanel
import com.ta7weel.core.designsystem.theme.Sizes
import com.ta7weel.core.designsystem.theme.Spacing
import kotlinx.coroutines.launch

/** The home screen: choose files, paste a link, or repeat a recent conversion. */
@Composable
fun ConvertScreen(
    state: ConvertUiState,
    offline: Boolean,
    onChooseFiles: () -> Unit,
    onChoosePhotos: () -> Unit,
    onLink: (String) -> Unit,
    onBrowse: () -> Unit,
    onPreset: (PresetUi) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {}
) {
    ScreenLayout(stringResource(R.string.convert_title), modifier, actions = actions) {
        Column(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .widthIn(max = Sizes.readableWidth)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.screen)
                .padding(top = Spacing.s, bottom = Spacing.xl),
            verticalArrangement = Arrangement.spacedBy(Spacing.xl)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                SourcePanel(
                    title = stringResource(R.string.convert_choose_title),
                    supporting = stringResource(R.string.convert_choose_body),
                    icon = DesignR.drawable.ic_add_file,
                    onClick = onChooseFiles
                )
                // Android shows photos better in a picker of their own.
                QuietButton(
                    stringResource(R.string.convert_choose_photos),
                    onChoosePhotos,
                    Modifier.fillMaxWidth(),
                    DesignR.drawable.ic_image
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                LinkField(offline, onLink)
                QuietButton(
                    stringResource(R.string.convert_browse),
                    onBrowse,
                    Modifier.fillMaxWidth(),
                    DesignR.drawable.ic_web
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                when (state) {
                    ConvertUiState.Loading -> {
                        SectionTitle(stringResource(R.string.convert_recent))
                        LoadingState(rows = 3)
                    }

                    ConvertUiState.Failed -> ErrorState(
                        title = stringResource(R.string.convert_error_title),
                        body = stringResource(R.string.convert_error_body),
                        actionLabel = stringResource(R.string.convert_retry),
                        onAction = onRetry
                    )

                    is ConvertUiState.Ready -> {
                        SectionTitle(stringResource(R.string.convert_recent))
                        if (state.presets.isEmpty()) {
                            Text(
                                stringResource(R.string.convert_recent_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        state.presets.forEach { preset -> PresetRow(preset, onClick = { onPreset(preset) }) }
                    }
                }
            }
        }
    }
}

/** Takes a link that is typed or pasted. The clipboard is read only when the user taps "Paste". */
@Composable
private fun LinkField(offline: Boolean, onLink: (String) -> Unit) {
    var link by rememberSaveable { mutableStateOf("") }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val paste: () -> Unit = {
        scope.launch {
            link = clipboard.getClipEntry()?.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
                ?.trim().orEmpty()
            onLink(link)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        OutlinedTextField(
            value = link,
            onValueChange = { link = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.convert_link_label)) },
            leadingIcon = { Icon(painterResource(DesignR.drawable.ic_link), contentDescription = null) },
            trailingIcon = {
                val empty = link.isBlank()
                TextButton(
                    onClick = if (empty) paste else ({ onLink(link) }),
                    modifier = Modifier.padding(end = Spacing.xs).heightIn(min = Sizes.touch)
                ) {
                    Text(
                        stringResource(if (empty) R.string.convert_paste else R.string.convert_link_go),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            },
            keyboardActions = KeyboardActions(onGo = { if (link.isNotBlank()) onLink(link) }),
            singleLine = true,
            shape = MaterialTheme.shapes.medium,
            // An address is written left to right, also in Arabic.
            textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Go,
                autoCorrectEnabled = false
            )
        )
        if (offline) Notice(stringResource(R.string.convert_offline), DesignR.drawable.ic_offline)
    }
}

@Composable
private fun PresetRow(preset: PresetUi, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = MaterialTheme.shapes.medium, color = Color.Transparent) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = Sizes.mainButton).padding(vertical = Spacing.xs),
            horizontalArrangement = Arrangement.spacedBy(Spacing.m),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(preset.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            FormatCapsule(preset.source, preset.target)
        }
    }
}
