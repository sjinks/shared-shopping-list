package com.example.sharedshopping

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun Checklist(
    hasList: Boolean,
    unchecked: List<ItemRow>,
    checked: List<ItemRow>,
    model: ShoppingModel,
    dialogs: ShoppingDialogState,
    onRemove: (ItemRow) -> Unit,
    modifier: Modifier
) {
    LazyColumn(
        modifier.clipToBounds().testTag("checklist"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
    ) {
        if (!hasList) {
            item {
                NoLists(Modifier.fillParentMaxHeight()) { dialogs.listDialog = "new" }
            }
        } else if (unchecked.isEmpty() && checked.isEmpty()) {
            item { EmptyChecklist(Modifier.fillParentMaxHeight()) }
        }
        groceryRows(unchecked, model, dialogs, onRemove)
        if (checked.isNotEmpty()) {
            item {
                Text(
                    stringResource(R.string.completed),
                    Modifier.padding(top = 16.dp, bottom = 4.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        groceryRows(checked, model, dialogs, onRemove)
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.groceryRows(
    rows: List<ItemRow>,
    model: ShoppingModel,
    dialogs: ShoppingDialogState,
    onRemove: (ItemRow) -> Unit
) {
    items(rows, key = { it.id }) { row ->
        GroceryRow(
            row,
            canUp = rows.firstOrNull()?.id != row.id,
            canDown = rows.lastOrNull()?.id != row.id,
            onToggle = { model.check(row.id, it) },
            onEdit = { dialogs.editItem = row },
            onMove = { model.move(row.id, it) },
            onDelete = { onRemove(row) }
        )
    }
}

@Composable
private fun NoLists(modifier: Modifier, onNewList: () -> Unit) {
    Column(
        modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        EmptyChecklistGlyph()
        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(R.string.no_lists),
            style = MaterialTheme.typography.titleLarge,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        Spacer(Modifier.height(12.dp))
        ActionSurface(stringResource(R.string.new_list), accent = true, onClick = onNewList)
    }
}

@Composable
private fun EmptyChecklist(modifier: Modifier) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        EmptyChecklistGlyph()
        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(R.string.empty_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.empty_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }
}
