package com.example.sharedshopping

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable internal fun EntryField(value: String, onChange: (String) -> Unit, onAdd: () -> Unit, modifier: Modifier) {
    OutlinedTextField(
        value,
        onValueChange = {
            if (it.length <= MAX_ITEM_NAME_LENGTH) onChange(it)
        },
        modifier = modifier.testTag("quick-add"),
        label = {
            Text(stringResource(R.string.quick_add_label))
        },
        placeholder = { Text(stringResource(R.string.quick_add_placeholder)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = {
            onAdd()
        })
    )
}

/** Vector controls keep actual clickable bounds at 48dp regardless of text or font scale. */
internal enum class ControlGlyph { CHEVRON, OVERFLOW }

@Composable private fun Glyph(glyph: ControlGlyph, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(24.dp)) {
        val w = size.width
        val h = size.height
        when (glyph) {
            ControlGlyph.CHEVRON -> {
                drawLine(
                    color,
                    Offset(w * .28f, h * .40f),
                    Offset(w * .50f, h * .62f),
                    strokeWidth = w * .085f,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color,
                    Offset(w * .50f, h * .62f),
                    Offset(w * .72f, h * .40f),
                    strokeWidth = w * .085f,
                    cap = StrokeCap.Round
                )
            }

            ControlGlyph.OVERFLOW -> for (y in listOf(.26f, .50f, .74f)) {
                drawCircle(color, radius = w * .085f, center = Offset(w * .50f, h * y))
            }
        }
    }
}

@Composable internal fun ListTitle(name: String, description: String, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp).semantics {
            contentDescription = description
            role =
                Role.Button
        },
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        shape = MaterialTheme.shapes.medium
    ) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                name,
                Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.width(6.dp))
            Glyph(ControlGlyph.CHEVRON, MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
internal fun IconControl(glyph: ControlGlyph, description: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier.size(48.dp).semantics {
            contentDescription = description
            role = Role.Button
        },
        shape = CircleShape,
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Glyph(glyph, MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable internal fun AddControl(modifier: Modifier, enabled: Boolean, onClick: () -> Unit) {
    // Keep a word label rather than an ambiguous '+' for a first-time shopper.
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 56.dp).semantics {
            role = Role.Button
        },
        color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (enabled) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        shape = MaterialTheme.shapes.medium
    ) {
        Box(
            Modifier.heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                stringResource(R.string.add_item),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable internal fun EmptyChecklistGlyph() {
    val ink = MaterialTheme.colorScheme.primary
    Box(
        Modifier.size(68.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(40.dp)) {
            val w = size.width
            val h = size.height
            val line = w * .045f
            drawRoundRect(
                ink,
                topLeft = Offset(w * .16f, h * .10f),
                size = Size(w * .68f, h * .80f),
                cornerRadius = CornerRadius(w * .08f),
                style = Stroke(line)
            )
            for (y in listOf(.33f, .55f, .74f)) {
                drawLine(
                    ink,
                    Offset(w * .28f, h * (y - .02f)),
                    Offset(w * .33f, h * (y + .03f)),
                    line,
                    cap = StrokeCap.Round
                )
                drawLine(
                    ink,
                    Offset(w * .33f, h * (y + .03f)),
                    Offset(w * .41f, h * (y - .06f)),
                    line,
                    cap = StrokeCap.Round
                )
                drawLine(ink, Offset(w * .50f, h * y), Offset(w * .70f, h * y), line, cap = StrokeCap.Round)
            }
        }
    }
}

@Composable internal fun ActionSurface(
    text: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    accent: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val semantics = if (description == null) Modifier else Modifier.semantics { contentDescription = description }
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 48.dp).then(semantics),
        color = if (accent && enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
        contentColor = if (accent &&
            enabled
        ) {
            MaterialTheme.colorScheme.onPrimary
        } else if (enabled) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        border = if (accent && enabled) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        shape = MaterialTheme.shapes.medium
    ) {
        Box(
            Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text,
                style = MaterialTheme.typography.labelLarge,
                maxLines = if (description != null) {
                    3
                } else {
                    Int.MAX_VALUE
                },
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable internal fun GroceryRow(
    row: ItemRow,
    canUp: Boolean,
    canDown: Boolean,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onMove: (Int) -> Unit,
    onDelete: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).heightIn(
                min = 52.dp
            ).toggleable(value = row.checked, role = Role.Checkbox, onValueChange = onToggle).padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(row.checked, onCheckedChange = null, modifier = Modifier.padding(end = 8.dp))
            GroceryItemText(row, Modifier.weight(1f).padding(end = 4.dp))
        }
        Box {
            IconControl(
                ControlGlyph.OVERFLOW,
                stringResource(R.string.item_actions, row.name),
                Modifier.testTag("item-actions-" + row.id)
            ) {
                menu = true
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.edit_item)) }, onClick = {
                    menu = false
                    onEdit()
                })
                DropdownMenuItem(text = { Text(stringResource(R.string.move_up)) }, enabled = canUp, onClick = {
                    menu = false
                    onMove(-1)
                })
                DropdownMenuItem(text = { Text(stringResource(R.string.move_down)) }, enabled = canDown, onClick = {
                    menu = false
                    onMove(1)
                })
                DropdownMenuItem(text = { Text(stringResource(R.string.delete)) }, onClick = {
                    menu = false
                    onDelete()
                })
            }
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = .22f))
}

@Composable
private fun GroceryItemText(row: ItemRow, modifier: Modifier) {
    Column(modifier) {
        Text(
            row.name,
            style = MaterialTheme.typography.bodyLarge,
            textDecoration = if (row.checked) TextDecoration.LineThrough else TextDecoration.None,
            color = if (row.checked) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.onSurface
            }
        )
        val secondary = listOf(row.quantity, row.note).filter { it.isNotBlank() }.joinToString(" · ")
        if (secondary.isNotBlank()) {
            Text(
                secondary,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
