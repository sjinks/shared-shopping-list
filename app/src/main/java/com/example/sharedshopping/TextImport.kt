package com.example.sharedshopping

private const val MAX_IMPORT_HEADING_LENGTH = 240

private val secretShape = Regex("(?i)(?<![0-9a-f])[0-9a-f]{64}(?![0-9a-f])")
internal fun validImportedRow(row: ImportRow): Boolean =
    validName(row.name) && validText(row.quantity, MAX_QUANTITY_LENGTH) && validText(row.note, MAX_NOTE_LENGTH) &&
        listOf(row.name, row.quantity, row.note).none { secretShape.containsMatchIn(it) }

internal fun textImportLines(raw: String): List<String> = if (raw.length >
    MAX_IMPORT_TEXT_LENGTH
) {
    emptyList()
} else {
    raw.lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
}

private fun marked(line: String) = line.startsWith("• ") || line.startsWith("✓ ") || line.startsWith("- ")
internal fun explicitExportHeader(raw: String): Boolean {
    val lines = textImportLines(raw)
    return lines.isNotEmpty() && lines.first().startsWith("# ") &&
        lines.drop(1).all { it.startsWith("• ") || it.startsWith("✓ ") }
}
internal fun possibleImportTitle(raw: String): String? {
    val lines = textImportLines(raw)
    return lines.firstOrNull()?.takeIf {
        (lines.size > 1 || it.startsWith("# ")) && !marked(it) &&
            !secretShape.containsMatchIn(it)
    }?.removePrefix("# ")?.take(MAX_IMPORT_HEADING_LENGTH)
}

private fun decodeField(text: String): String = buildString {
    var i = 0
    while (i < text.length) {
        val c = text[i++]
        if (c != '\\' || i >= text.length) {
            append(c)
            continue
        }
        when (val n = text[i]) {
            '\\', '—', '(', ')' -> {
                append(n)
                i++
            }

            'n' -> {
                append('\n')
                i++
            }

            'r' -> {
                append('\r')
                i++
            }

            't' -> {
                append('\t')
                i++
            }

            else -> append(c)
        }
    }
}
private fun unescaped(text: String, index: Int): Boolean {
    var i = index - 1
    var slashes = 0
    while (i >= 0 && text[i] == '\\') {
        slashes++
        i--
    }
    return slashes % 2 == 0
}
private fun parseFormatted(text: String, checked: Boolean): ImportRow {
    var main = text
    var note = ""
    // The encoded export escapes any literal parentheses and em dash. With
    // legacy text, the user must choose formatted interpretation and can inspect
    // every separated field before confirming.
    if (main.endsWith(")") && unescaped(main, main.lastIndex)) {
        val noteStart = (0 until main.lastIndex).lastOrNull { i ->
            main[i] == '(' && i > 0 && main[i - 1] == ' ' &&
                unescaped(main, i)
        }
        if (noteStart != null) {
            note = decodeField(main.substring(noteStart + 1, main.lastIndex))
            main = main.substring(0, noteStart - 1)
        }
    }
    val separator = (0 until main.length).firstOrNull { i ->
        main[i] == '—' && i > 0 && i + 1 < main.length && main[i - 1] == ' ' &&
            main[i + 1] == ' ' &&
            unescaped(main, i)
    }
    val name = if (separator == null) decodeField(main) else decodeField(main.substring(0, separator - 1))
    val quantity = if (separator == null) "" else decodeField(main.substring(separator + 2))
    return ImportRow(name.trim(), quantity.trim(), note.trim(), checked)
}
internal fun parseImportRows(raw: String, skipHeading: Boolean = false, formatted: Boolean = false): List<ImportRow> {
    val lines = textImportLines(raw)
    // A secret line is rejected even if someone marks it as a title.
    if (lines.isEmpty() || secretShape.containsMatchIn(raw)) return emptyList()
    if (skipHeading && possibleImportTitle(raw) == null) return emptyList()
    val selected = if (skipHeading) lines.drop(1) else lines
    if (selected.size !in 1..MAX_IMPORT_ITEMS) return emptyList()
    val items = selected.map { line ->
        val checked = line.startsWith("✓ ")
        val name = line.removePrefix("• ").removePrefix("✓ ").removePrefix("- ").trim()
        if (formatted && marked(line)) parseFormatted(name, checked) else ImportRow(name, checked = checked)
    }
    return items.takeIf { it.all(::validImportedRow) }.orEmpty()
}

/** Plain list compatibility: use the same bounded parser and never infer a title. */
internal fun parseSharedText(raw: String): List<String> =
    parseImportRows(raw, skipHeading = false, formatted = false).map { it.name }
