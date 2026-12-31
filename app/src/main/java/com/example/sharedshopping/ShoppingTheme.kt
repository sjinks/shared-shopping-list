package com.example.sharedshopping

import androidx.compose.foundation.background
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

internal fun shoppingColors(dark: Boolean): ColorScheme = if (dark) {
    darkColorScheme(
        primary = Color(0xFFA7D9AF),
        onPrimary = Color(0xFF12391F),
        primaryContainer = Color(0xFF245033),
        onPrimaryContainer = Color(0xFFD6F7DB),
        background = Color(0xFF101913),
        onBackground = Color(0xFFE9F0E9),
        surface = Color(0xFF17221A),
        onSurface = Color(0xFFE9F0E9),
        surfaceVariant = Color(0xFF28362C),
        onSurfaceVariant = Color(0xFFD0DDD2),
        outline = Color(0xFF9BAFA0)
    )
} else {
    lightColorScheme(
        primary = Color(0xFF166534),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFCDEED2),
        onPrimaryContainer = Color(0xFF12391F),
        background = Color(0xFFF6F9F5),
        onBackground = Color(0xFF18251A),
        surface = Color.White,
        onSurface = Color(0xFF18251A),
        surfaceVariant = Color(0xFFE7EFE7),
        onSurfaceVariant = Color(0xFF425348),
        outline = Color(0xFF63776A)
    )
}
