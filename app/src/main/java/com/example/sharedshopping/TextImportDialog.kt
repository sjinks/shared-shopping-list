package com.example.sharedshopping

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private const val IMPORT_INPUT_LIMIT = MAX_IMPORT_TEXT_LENGTH + 1

@Composable
internal fun TextImportDialog(
    listName: String,
    initial: String,
    fromShare: Boolean,
    onDismiss: () -> Unit,
    onImport: (List<ImportRow>, (Boolean) -> Unit) -> Unit
) {
    // Paste text is transient, not saved to Android's instance-state bundle.
    var raw by remember(initial) { mutableStateOf(initial) }
    var preview by remember(initial, fromShare) { mutableStateOf(fromShare) }
    var heading by remember(initial) { mutableStateOf(explicitExportHeader(initial)) }
    var formatted by remember(initial) { mutableStateOf(explicitExportHeader(initial)) }
    val title = possibleImportTitle(raw)
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val rows = if (preview) parseImportRows(raw, heading && title != null, formatted) else emptyList()

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(if (preview) R.string.import_preview else R.string.import_from_text)) },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (!preview) {
                    PasteInput(raw) { raw = it.take(IMPORT_INPUT_LIMIT) }
                } else {
                    ImportPreview(
                        listName, title, rows, heading, formatted, busy, failed, fromShare,
                        onHeadingChange = {
                            heading = it
                            failed = false
                        },
                        onFormattedChange = {
                            formatted = it
                            failed = false
                        },
                        onEdit = {
                            preview = false
                            failed = false
                        }
                    )
                }
            }
        },
        confirmButton = {
            ImportPrimaryAction(preview, raw, rows, busy, onPreview = {
                heading = explicitExportHeader(raw)
                formatted = heading
                preview = true
            }, onConfirm = {
                busy = true
                failed = false
                onImport(rows) { ok ->
                    busy = false
                    failed = !ok
                }
            })
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

@Composable
private fun PasteInput(raw: String, onChanged: (String) -> Unit) {
    Text(stringResource(R.string.import_paste_explanation))
    OutlinedTextField(
        raw,
        onValueChange = onChanged,
        label = { Text(stringResource(R.string.import_text_label)) },
        modifier = Modifier.fillMaxWidth().testTag("import-text"),
        minLines = 3,
        maxLines = 6
    )
}

@Composable
private fun ImportPreview(
    listName: String,
    title: String?,
    rows: List<ImportRow>,
    heading: Boolean,
    formatted: Boolean,
    busy: Boolean,
    failed: Boolean,
    fromShare: Boolean,
    onHeadingChange: (Boolean) -> Unit,
    onFormattedChange: (Boolean) -> Unit,
    onEdit: () -> Unit
) {
    if (title != null) {
        ImportOption(stringResource(R.string.import_title_checkbox, title), heading, !busy, onHeadingChange)
    }
    ImportOption(stringResource(R.string.import_formatted_checkbox), formatted, !busy, onFormattedChange)
    if (rows.isEmpty()) {
        Text(
            stringResource(R.string.import_invalid),
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.testTag("import-invalid").semantics { liveRegion = LiveRegionMode.Polite }
        )
    } else {
        ImportRows(listName, rows)
    }
    if (failed) Text(stringResource(R.string.operation_failed), color = MaterialTheme.colorScheme.error)
    if (!fromShare) {
        TextButton(enabled = !busy, onClick = onEdit) { Text(stringResource(R.string.import_edit_text)) }
    }
}

@Composable
private fun ImportOption(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked, null)
        Spacer(Modifier.width(8.dp))
        Text(label)
    }
}

@Composable
private fun ImportRows(listName: String, rows: List<ImportRow>) {
    Text(stringResource(R.string.import_confirm, listName, rows.size), fontWeight = FontWeight.SemiBold)
    rows.forEach { row ->
        Column(Modifier.fillMaxWidth()) {
            Text((if (row.checked) "✓ " else "• ") + row.name)
            val details = listOf(row.quantity, row.note).filter { it.isNotBlank() }.joinToString(" · ")
            if (details.isNotEmpty()) {
                Text(
                    details,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ImportPrimaryAction(
    preview: Boolean,
    raw: String,
    rows: List<ImportRow>,
    busy: Boolean,
    onPreview: () -> Unit,
    onConfirm: () -> Unit
) {
    if (preview) {
        TextButton(
            enabled = rows.isNotEmpty() && !busy,
            modifier = Modifier.testTag("import-confirm"),
            onClick = onConfirm
        ) { Text(stringResource(R.string.import_items)) }
    } else {
        TextButton(
            enabled = raw.isNotBlank(),
            modifier = Modifier.testTag("import-preview"),
            onClick = onPreview
        ) { Text(stringResource(R.string.import_preview)) }
    }
}
