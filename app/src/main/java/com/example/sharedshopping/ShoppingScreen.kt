package com.example.sharedshopping

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

@Composable
internal fun ShoppingScreen(model: ShoppingModel, incoming: String? = null, clearIncoming: () -> Unit = {}) {
    val lists by model.lists.collectAsStateWithLifecycle()
    val allItems by model.items.collectAsStateWithLifecycle()
    val suggestions by model.suggestions.collectAsStateWithLifecycle()
    val session by model.session.collectAsStateWithLifecycle()
    val pending by model.pending.collectAsStateWithLifecycle()
    val syncState by model.syncState.collectAsStateWithLifecycle()
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = lists.firstOrNull { it.id == selectedId } ?: lists.firstOrNull()
    val listItems = allItems.filter { it.listId == selected?.id }
    val (checked, unchecked) = listItems.partition { it.checked }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val undoText = stringResource(R.string.undo)
    val removedText = stringResource(R.string.item_removed)
    val dialogs = remember { ShoppingDialogState() }
    var input by rememberSaveable(selected?.id) { mutableStateOf("") }

    LaunchedEffect(model) { model.error.collect { snackbar.showSnackbar(context.getString(it)) } }

    fun add(text: String) {
        val id = selected?.id ?: return
        if (validName(text)) {
            model.addItem(id, text)
            input = ""
        }
    }

    fun remove(row: ItemRow) {
        model.remove(row.id) { deleted ->
            scope.launch {
                snackbar.currentSnackbarData?.dismiss()
                if (snackbar.showSnackbar(removedText, undoText) == SnackbarResult.ActionPerformed) model.undo(deleted)
            }
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
            ListHeader(
                lists, selected, checked.size, listItems.size, session, pending, syncState,
                model, dialogs, onSelect = { selectedId = it },
                onRefresh = { scope.launch { model.refresh() } },
                onShareText = {
                    selected?.let { shareText(context, formatSharedText(it.name, listItems), R.string.send_text_copy) }
                }
            )
            HorizontalDivider()
            Checklist(
                selected != null,
                unchecked,
                checked,
                model,
                dialogs,
                onRemove = ::remove,
                modifier = Modifier.fillMaxWidth().weight(1f)
            )
            SnackbarHost(snackbar, Modifier.padding(horizontal = 8.dp))
            if (selected != null) {
                QuickAdd(
                    input,
                    suggestions,
                    onChange = { input = it },
                    onSubmit = { add(input) },
                    onAddSuggestion = ::add
                )
            }
        }
    }
    ListDialogs(model, dialogs, selected, incoming, clearIncoming, onSelect = { selectedId = it })
    HouseholdDialogs(model, dialogs, selected, session)
}

internal fun shareText(context: android.content.Context, text: String, title: Int) {
    context.startActivity(
        Intent.createChooser(
            Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text),
            context.getString(title)
        )
    )
}
