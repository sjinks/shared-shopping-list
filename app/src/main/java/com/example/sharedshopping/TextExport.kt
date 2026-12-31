package com.example.sharedshopping

/** Keep the copy readable while escaping the few delimiters used by this format. */
private fun encodeField(text: String): String = buildString {
    text.forEach { c ->
        when (c) {
            '\\', '—', '(', ')' -> {
                append('\\')
                append(c)
            }

            '\n' -> append("\\n")

            '\r' -> append("\\r")

            '\t' -> append("\\t")

            else -> append(c)
        }
    }
}

internal fun formatSharedText(title: String, rows: List<ItemRow>): String = buildString {
    append("# ")
    appendLine(encodeField(title))
    rows.forEach {
        append(if (it.checked) "✓ " else "• ")
        append(encodeField(it.name))
        if (it.quantity.isNotBlank()) {
            append(" — ")
            append(encodeField(it.quantity))
        }
        if (it.note.isNotBlank()) {
            append(" (")
            append(encodeField(it.note))
            append(')')
        }
        appendLine()
    }
}
