package com.example.sharedshopping

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.dp

@Composable
internal fun ListDialogs(
    model: ShoppingModel,
    dialogs: ShoppingDialogState,
    selected: ListRow?,
    incoming: String?,
    clearIncoming: () -> Unit,
    onSelect: (String?) -> Unit
) {
    if ((incoming != null || dialogs.pasteImport) && selected != null) {
        // Freeze the destination for this preview. A remote update must not retarget an import.
        val destination = remember(incoming, dialogs.pasteImport) { selected }
        val label = stringResource(
            if (destination.shared) R.string.shared_list_option else R.string.local_list_option,
            destination.name
        )
        val dismiss = {
            dialogs.pasteImport = false
            clearIncoming()
        }
        TextImportDialog(
            label,
            initial = incoming.orEmpty(),
            fromShare = incoming != null,
            onDismiss = dismiss
        ) {
                rows,
                finished
            ->
            model.importItems(destination, rows) { success ->
                finished(success)
                if (success) dismiss()
            }
        }
    }
    dialogs.listDialog?.let { mode ->
        val creating = mode == "new"
        NameDialog(
            title = stringResource(if (creating) R.string.new_list else R.string.rename_list),
            initial = if (creating) "" else selected?.name.orEmpty(),
            onDismiss = { dialogs.listDialog = null }
        ) { name ->
            if (creating) model.addList(name) { onSelect(it) } else selected?.let { model.rename(it.id, name) }
            dialogs.listDialog = null
        }
    }
    dialogs.editItem?.let { item ->
        ItemEditDialog(item, onDismiss = { dialogs.editItem = null }) { name, qty, note ->
            model.edit(item, name, qty, note)
            dialogs.editItem = null
        }
    }
    if (dialogs.deleteConfirm && selected != null) {
        ConfirmDialog(
            stringResource(R.string.delete_list),
            stringResource(R.string.delete_list_confirm, selected.name),
            stringResource(R.string.delete),
            { dialogs.deleteConfirm = false }
        ) {
            model.delete(selected.id)
            onSelect(null)
            dialogs.deleteConfirm = false
        }
    }
}

@Composable
internal fun HouseholdDialogs(
    model: ShoppingModel,
    dialogs: ShoppingDialogState,
    selected: ListRow?,
    session: SessionRow?
) {
    if (dialogs.pairDialog) {
        PairDialog(onDismiss = { dialogs.pairDialog = false }) { request, complete ->
            model.pair(request) { failure ->
                complete(failure)
                if (failure == null) dialogs.pairDialog = false
            }
        }
    }
    if (dialogs.shareConfirm && selected != null) {
        ConfirmDialog(
            stringResource(R.string.share_live),
            stringResource(R.string.share_confirm, selected.name),
            stringResource(R.string.share_live),
            { dialogs.shareConfirm = false }
        ) {
            model.share(selected.id)
            dialogs.shareConfirm = false
        }
    }
    dialogs.disconnectConfirm?.let { remote -> DisconnectDialog(model, dialogs, session, remote) }
    dialogs.inviteCode?.let { code -> InviteDialog(dialogs, code) }
    dialogs.devices?.let { members -> DevicesDialog(dialogs, members) }
    dialogs.revokeDevice?.let { member ->
        ConfirmDialog(
            stringResource(R.string.revoke_device),
            stringResource(R.string.revoke_confirm, member.name),
            stringResource(R.string.confirm),
            { dialogs.revokeDevice = null }
        ) {
            model.revoke(member.id) {
                dialogs.revokeDevice = null
                model.devices { dialogs.devices = it }
            }
        }
    }
}

@Composable
private fun DisconnectDialog(
    model: ShoppingModel,
    dialogs: ShoppingDialogState,
    session: SessionRow?,
    remote: Boolean
) {
    val (title, body) = when {
        !remote -> R.string.forget_pairing to R.string.forget_confirm
        session?.role == "owner" -> R.string.delete_household to R.string.delete_household_confirm
        else -> R.string.leave_household to R.string.leave_household_confirm
    }
    ConfirmDialog(
        stringResource(title),
        stringResource(body),
        stringResource(R.string.confirm),
        { dialogs.disconnectConfirm = null }
    ) { model.disconnect(remote) { dialogs.disconnectConfirm = null } }
}

@Composable
private fun InviteDialog(dialogs: ShoppingDialogState, code: String) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = { dialogs.inviteCode = null },
        title = { Text(stringResource(R.string.invite_partner)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.invite_explained))
                androidx.compose.foundation.text.selection.SelectionContainer {
                    Text(code, Modifier.padding(top = 12.dp))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                shareText(context, code, R.string.invite_partner)
                dialogs.inviteCode = null
            }) { Text(stringResource(R.string.send_invite)) }
        },
        dismissButton = {
            TextButton(onClick = { dialogs.inviteCode = null }) { Text(stringResource(R.string.close)) }
        }
    )
}

@Composable
private fun DevicesDialog(dialogs: ShoppingDialogState, members: List<DeviceMember>) {
    AlertDialog(
        onDismissRequest = { dialogs.devices = null },
        title = { Text(stringResource(R.string.manage_devices)) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                members.forEach { member ->
                    Text(member.name, style = MaterialTheme.typography.titleMedium)
                    if (member.role == "member") {
                        ActionSurface(stringResource(R.string.revoke_device)) { dialogs.revokeDevice = member }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { dialogs.devices = null }) { Text(stringResource(R.string.close)) }
        }
    )
}
