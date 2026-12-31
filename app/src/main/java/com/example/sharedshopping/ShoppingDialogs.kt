package com.example.sharedshopping

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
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

private const val ENDPOINT_INPUT_LIMIT = 500
private const val DEVICE_INPUT_LIMIT = MAX_DEVICE_NAME_LENGTH

@Composable
internal fun PairDialog(onDismiss: () -> Unit, onPair: (String, String, String?, (Boolean) -> Unit) -> Unit) {
    var endpoint by rememberSaveable { mutableStateOf("http://10.0.2.2:8787") }
    var name by rememberSaveable { mutableStateOf("") }
    var invite by remember { mutableStateOf("") }
    var joining by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val valid = validEndpoint(endpoint, BuildConfig.DEBUG) != null && validDeviceName(name) &&
        (!joining || invite.trim().matches(Regex("[0-9a-f]{64}")))

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.share_live)) },
        text = {
            PairFields(
                endpoint, name, invite, joining, failed,
                onEndpoint = { if (it.length <= ENDPOINT_INPUT_LIMIT) endpoint = it },
                onName = { if (it.length <= DEVICE_INPUT_LIMIT) name = it },
                onInvite = { if (it.length <= DEVICE_INPUT_LIMIT) invite = it },
                onJoining = { joining = it }
            )
        },
        confirmButton = {
            TextButton(enabled = valid && !busy, onClick = {
                busy = true
                failed = false
                onPair(endpoint, name, invite.trim().takeIf { joining }) { ok ->
                    busy = false
                    failed = !ok
                }
            }) {
                Text(stringResource(if (joining) R.string.join_household else R.string.create_household))
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

@Composable
private fun PairFields(
    endpoint: String,
    name: String,
    invite: String,
    joining: Boolean,
    failed: Boolean,
    onEndpoint: (String) -> Unit,
    onName: (String) -> Unit,
    onInvite: (String) -> Unit,
    onJoining: (Boolean) -> Unit
) {
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.development_sync_notice))
        if (failed) {
            Text(
                stringResource(R.string.pair_failed),
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
        }
        OutlinedTextField(
            endpoint,
            onEndpoint,
            label = { Text(stringResource(R.string.test_endpoint)) },
            singleLine = true,
            isError = validEndpoint(endpoint, BuildConfig.DEBUG) == null
        )
        OutlinedTextField(name, onName, label = { Text(stringResource(R.string.device_name)) }, singleLine = true)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .toggleable(joining, role = Role.Checkbox, onValueChange = onJoining),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(joining, null)
            Text(stringResource(R.string.join_household))
        }
        if (joining) {
            OutlinedTextField(invite, onInvite, label = {
                Text(stringResource(R.string.invite_code))
            }, singleLine = true)
        }
    }
}
