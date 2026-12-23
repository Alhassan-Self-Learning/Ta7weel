package com.ta7weel.feature.convert

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction

@Composable
internal fun PresetNameDialog(onSave: (String) -> Unit, onCancel: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    val save = { if (name.isNotBlank()) onSave(name) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.convert_save_preset)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(LONGEST_NAME) },
                label = { Text(stringResource(R.string.convert_preset_name)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { save() })
            )
        },
        confirmButton = {
            TextButton(onClick = save, enabled = name.isNotBlank()) { Text(stringResource(R.string.convert_save)) }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.convert_cancel)) } }
    )
}

private const val LONGEST_NAME = 40
