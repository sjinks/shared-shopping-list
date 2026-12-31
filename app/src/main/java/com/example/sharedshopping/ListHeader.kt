package com.example.sharedshopping

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

@Composable
internal fun ListHeader(
    lists: List<ListRow>,
    selected: ListRow?,
    checkedCount: Int,
    itemCount: Int,
    session: SessionRow?,
    pending: Int,
    syncState: SyncState,
    model: ShoppingModel,
    dialogs: ShoppingDialogState,
    onSelect: (String) -> Unit,
    onShareText: () -> Unit,
    onRefresh: () -> Unit
) {
    // The title is the picker; the chevron and overflow use standard navigation affordances.
    Column(
        Modifier.fillMaxWidth().zIndex(1f)
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 12.dp, vertical = 4.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                ListPicker(lists, selected, dialogs, onSelect, onNewList = { dialogs.listDialog = "new" })
            }
            if (selected != null) {
                ListActionsMenu(selected, session, model, dialogs, onShareText, onRefresh)
            }
        }
        if (selected != null) {
            if (itemCount > 0) {
                Text(
                    stringResource(R.string.progress, checkedCount, itemCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
                        .testTag("list-progress").semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
            if (selected.shared) SyncStatus(syncState, pending)
        }
    }
}

@Composable
private fun ListPicker(
    lists: List<ListRow>,
    selected: ListRow?,
    dialogs: ShoppingDialogState,
    onSelect: (String) -> Unit,
    onNewList: () -> Unit
) {
    val name = selected?.name ?: stringResource(R.string.no_lists)
    ListTitle(
        name = name,
        description = stringResource(R.string.switch_list, name),
        modifier = Modifier.fillMaxWidth().testTag("list-selector")
    ) { dialogs.listMenu = true }
    DropdownMenu(expanded = dialogs.listMenu, onDismissRequest = { dialogs.listMenu = false }) {
        lists.forEach { list ->
            val label = if (list.shared) R.string.shared_list_option else R.string.local_list_option
            DropdownMenuItem(
                text = { Text(stringResource(label, list.name)) },
                onClick = {
                    onSelect(list.id)
                    dialogs.listMenu = false
                }
            )
        }
        DropdownMenuItem(text = { Text(stringResource(R.string.new_list)) }, onClick = {
            onNewList()
            dialogs.listMenu = false
        })
    }
}

@Composable
private fun ListActionsMenu(
    selected: ListRow,
    session: SessionRow?,
    model: ShoppingModel,
    dialogs: ShoppingDialogState,
    onShareText: () -> Unit,
    onRefresh: () -> Unit
) {
    Box {
        IconControl(
            ControlGlyph.OVERFLOW,
            stringResource(R.string.list_actions),
            Modifier.testTag("list-actions")
        ) { dialogs.actionsMenu = true }
        DropdownMenu(expanded = dialogs.actionsMenu, onDismissRequest = { dialogs.actionsMenu = false }) {
            fun close() {
                dialogs.actionsMenu = false
            }
            ActionMenuItem(R.string.new_list, ::close) { dialogs.listDialog = "new" }
            ActionMenuItem(R.string.rename_list, ::close) { dialogs.listDialog = "rename" }
            ActionMenuItem(R.string.send_text_copy, ::close, onShareText)
            ActionMenuItem(R.string.import_from_text, ::close) { dialogs.pasteImport = true }
            if (BuildConfig.DEBUG) {
                HouseholdMenuItems(selected, session, model, dialogs, ::close, onRefresh)
            }
            ActionMenuItem(R.string.delete_list, ::close) { dialogs.deleteConfirm = true }
        }
    }
}

@Composable
private fun ActionMenuItem(label: Int, close: () -> Unit, action: () -> Unit) {
    DropdownMenuItem(
        text = { Text(stringResource(label)) },
        onClick = {
            close()
            action()
        }
    )
}

@Composable
private fun HouseholdMenuItems(
    selected: ListRow,
    session: SessionRow?,
    model: ShoppingModel,
    dialogs: ShoppingDialogState,
    close: () -> Unit,
    onRefresh: () -> Unit
) {
    if (session == null) {
        ActionMenuItem(R.string.share_live, close) { dialogs.pairDialog = true }
    } else {
        if (!selected.shared) {
            ActionMenuItem(R.string.share_live, close) { dialogs.shareConfirm = true }
        }
        if (session.role == "owner") {
            ActionMenuItem(R.string.invite_partner, close) { model.invite { dialogs.inviteCode = it } }
            ActionMenuItem(R.string.manage_devices, close) { model.devices { dialogs.devices = it } }
        }
        ActionMenuItem(R.string.sync_now, close, onRefresh)
        val disconnectLabel = if (session.role == "owner") R.string.delete_household else R.string.leave_household
        ActionMenuItem(disconnectLabel, close) { dialogs.disconnectConfirm = true }
        ActionMenuItem(R.string.forget_pairing, close) { dialogs.disconnectConfirm = false }
    }
}

@Composable
private fun SyncStatus(syncState: SyncState, pending: Int) {
    val message = when {
        syncState == SyncState.AUTH -> stringResource(R.string.sync_auth)
        syncState == SyncState.OFFLINE -> stringResource(R.string.sync_offline, pending)
        syncState == SyncState.FAILED -> stringResource(R.string.sync_failed, pending)
        syncState == SyncState.RATE_LIMITED -> stringResource(R.string.sync_rate_limited, pending)
        pending > 0 -> stringResource(R.string.sync_pending, pending)
        syncState == SyncState.SYNCING -> stringResource(R.string.syncing)
        syncState == SyncState.DONE -> stringResource(R.string.sync_done)
        syncState == SyncState.CONFLICT -> stringResource(R.string.sync_conflict)
        else -> stringResource(R.string.sync_waiting)
    }
    Text(
        message,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(start = 4.dp, bottom = 6.dp).semantics { liveRegion = LiveRegionMode.Polite }
    )
}
