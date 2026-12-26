package com.example.sharedshopping

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** State for dialogs which belong to the screen, not to individual rows. */
internal class ShoppingDialogState {
    var listMenu by mutableStateOf(false)
    var actionsMenu by mutableStateOf(false)
    var listDialog by mutableStateOf<String?>(null)
    var pasteImport by mutableStateOf(false)
    var editItem by mutableStateOf<ItemRow?>(null)
    var pairDialog by mutableStateOf(false)
    var shareConfirm by mutableStateOf(false)
    var deleteConfirm by mutableStateOf(false)
    var disconnectConfirm by mutableStateOf<Boolean?>(null)
    var inviteCode by mutableStateOf<String?>(null)
    var devices by mutableStateOf<List<DeviceMember>?>(null)
    var revokeDevice by mutableStateOf<DeviceMember?>(null)
}
