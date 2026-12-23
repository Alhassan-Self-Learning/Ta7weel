package com.ta7weel.feature.library

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import com.ta7weel.core.designsystem.component.DialogButton
import com.ta7weel.core.files.SafeName

@Composable
internal fun DeleteDialog(count: Int, onDelete: () -> Unit, onCancel: () -> Unit) = Question(
    title = rememberLibraryTexts().counted(R.plurals.library_delete_title, count),
    body = stringResource(R.string.library_delete_body),
    yes = stringResource(R.string.library_delete),
    no = stringResource(R.string.library_cancel),
    onYes = onDelete,
    onNo = onCancel
)

/** For files that Android does not let Ta7weel delete, not even after asking. */
@Composable
internal fun RemoveAnywayDialog(count: Int, onRemove: () -> Unit, onKeep: () -> Unit) = Question(
    title = rememberLibraryTexts().counted(R.plurals.library_refused_title, count),
    body = stringResource(R.string.library_refused_body),
    yes = stringResource(R.string.library_remove),
    no = stringResource(R.string.library_keep),
    onYes = onRemove,
    onNo = onKeep
)

@Composable
private fun Question(title: String, body: String, yes: String, no: String, onYes: () -> Unit, onNo: () -> Unit) =
    AlertDialog(
        onDismissRequest = onNo,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = { DialogButton(yes, onYes) },
        dismissButton = { DialogButton(no, onNo) }
    )

/** [current] is the whole name. Its ending cannot be changed, because it says what is in the file. */
@Composable
internal fun RenameDialog(current: String, onRename: (String) -> Unit, onCancel: () -> Unit) {
    val base = SafeName.baseOf(current)
    var name by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(base, TextRange(0, base.length)))
    }
    val isUsable = SafeName.renamed(name.text, current) != null
    val rename = { if (isUsable) onRename(name.text) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(focus) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.library_rename_title)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                modifier = Modifier.focusRequester(focus),
                label = { Text(stringResource(R.string.library_rename_label)) },
                suffix = { Text(current.removePrefix(base)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { rename() })
            )
        },
        confirmButton = {
            DialogButton(stringResource(R.string.library_rename), rename, enabled = isUsable)
        },
        dismissButton = { DialogButton(stringResource(R.string.library_cancel), onCancel) }
    )
}
