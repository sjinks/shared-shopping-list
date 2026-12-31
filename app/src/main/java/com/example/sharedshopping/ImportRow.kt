package com.example.sharedshopping

/** User-reviewed import data. Titles are not silently treated as metadata. */
internal data class ImportRow(
    val name: String,
    val quantity: String = "",
    val note: String = "",
    val checked: Boolean = false
)
