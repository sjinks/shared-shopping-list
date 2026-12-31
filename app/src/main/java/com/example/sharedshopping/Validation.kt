package com.example.sharedshopping

import java.util.UUID

internal const val MAX_ITEM_NAME_LENGTH = 120
internal const val MAX_QUANTITY_LENGTH = 40
internal const val MAX_NOTE_LENGTH = 240
internal const val MAX_DEVICE_NAME_LENGTH = 80
internal const val MAX_IMPORT_ITEMS = 100
internal const val MAX_IMPORT_TEXT_LENGTH = 20_000
internal const val MAX_ITEM_POSITION = 1_000_000_000
internal const val ITEM_POSITION_STEP = 1000

internal fun uid(): String = UUID.randomUUID().toString()
internal fun validText(s: String, max: Int): Boolean {
    if (s.length > max) return false
    var i = 0
    while (i < s.length) {
        val c = s[i]
        if (forbiddenControl(c)) return false
        if (Character.isHighSurrogate(c)) {
            if (i + 1 >= s.length || !Character.isLowSurrogate(s[i + 1])) return false
            i++
        } else if (Character.isLowSurrogate(c)) {
            return false
        }
        i++
    }
    return true
}
internal fun validName(s: String) = s.trim().isNotEmpty() && validText(s.trim(), MAX_ITEM_NAME_LENGTH)
internal fun validDeviceName(s: String) = s.trim().isNotEmpty() && validText(s.trim(), MAX_DEVICE_NAME_LENGTH)
internal fun positionAfter(last: Int?): Int =
    ((last ?: 0).toLong() + ITEM_POSITION_STEP).coerceAtMost(MAX_ITEM_POSITION.toLong()).toInt()

// Allow tab, newline and carriage return; reject the remaining ASCII controls.
private fun forbiddenControl(c: Char): Boolean = when (c.code) {
    in 0..8, in 11..12, in 14..31, 127 -> true
    else -> false
}
