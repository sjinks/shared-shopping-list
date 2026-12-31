package com.example.sharedshopping

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuickAdd(
    input: String,
    suggestions: List<SuggestionRow>,
    onChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onAddSuggestion: (String) -> Unit
) {
    val large = LocalDensity.current.fontScale > 1.3f
    val nativeSuggestions = stringArrayResource(R.array.common_grocery_items)
    val matches = matchingSuggestions(input, suggestions, nativeSuggestions, if (large) 1 else 3)
    Surface(modifier = Modifier.zIndex(1f), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth()) {
            HorizontalDivider()
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                if (matches.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(bottom = 4.dp)
                    ) {
                        matches.forEach { name ->
                            ActionSurface(name, description = stringResource(R.string.add_suggestion, name)) {
                                onAddSuggestion(name)
                            }
                        }
                    }
                }
                if (large) {
                    EntryField(input, onChange, onSubmit, Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    AddControl(Modifier.fillMaxWidth().testTag("add-item"), validName(input), onSubmit)
                } else {
                    // Align to the visual border below the floating label.
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        EntryField(input, onChange, onSubmit, Modifier.weight(1f))
                        AddControl(Modifier.testTag("add-item"), validName(input), onSubmit)
                    }
                }
            }
        }
    }
}

private fun matchingSuggestions(
    input: String,
    suggestions: List<SuggestionRow>,
    nativeSuggestions: Array<String>,
    limit: Int
): List<String> {
    if (input.isBlank()) return emptyList()
    val query = input.trim()
    return (suggestions.map { it.name } + nativeSuggestions)
        .distinctBy { it.lowercase(java.util.Locale.ROOT) }
        .filter { it.startsWith(query, true) && !it.equals(query, true) }
        .take(limit)
}
