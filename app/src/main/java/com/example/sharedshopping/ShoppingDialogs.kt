package com.example.sharedshopping

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

@Composable internal fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(name, {
                if (it.length <= MAX_ITEM_NAME_LENGTH) {
                    name = it
                }
            }, label = {
                Text(stringResource(R.string.list_name))
            }, modifier = Modifier.testTag("list-name"), singleLine = true)
        },
        confirmButton = {
            TextButton(enabled = validName(name), onClick = { onSave(name) }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

@Composable internal fun ItemEditDialog(row: ItemRow, onDismiss: () -> Unit, onSave: (String, String, String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(row.name) }
    var qty by rememberSaveable { mutableStateOf(row.quantity) }
    var note by rememberSaveable { mutableStateOf(row.note) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.edit_item)) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name, {
                if (it.length <= MAX_ITEM_NAME_LENGTH) {
                    name = it
                }
            }, label = { Text(stringResource(R.string.item_name)) }, singleLine = true)
            OutlinedTextField(qty, {
                if (it.length <= MAX_QUANTITY_LENGTH) {
                    qty = it
                }
            }, label = {
                Text(stringResource(R.string.quantity))
            }, modifier = Modifier.testTag("edit-quantity"), singleLine = true)
            OutlinedTextField(note, {
                if (it.length <= MAX_NOTE_LENGTH) {
                    note = it
                }
            }, label = { Text(stringResource(R.string.note)) }, modifier = Modifier.testTag("edit-note"))
        }
    }, confirmButton = {
        TextButton(
            enabled = validName(
                name
            ) && validText(qty, MAX_QUANTITY_LENGTH) && validText(note, MAX_NOTE_LENGTH),
            onClick = {
                onSave(name, qty, note)
            }
        ) { Text(stringResource(R.string.save)) }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}

@Composable
internal fun ConfirmDialog(title: String, body: String, action: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(title)
        },
        text = { Text(body, Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(action) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}
