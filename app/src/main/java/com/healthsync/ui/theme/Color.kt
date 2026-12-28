package com.healthsync.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// One green family on neutral greys. Red is kept for errors.

internal val LightColors = lightColorScheme(
    primary = Color(0xFF1F6B52),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCEDE4),
    onPrimaryContainer = Color(0xFF0E3B2C),
    secondary = Color(0xFF4F6359),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE3EAE6),
    onSecondaryContainer = Color(0xFF22332B),
    background = Color(0xFFF4F6F5),
    onBackground = Color(0xFF191C1B),
    surface = Color.White,
    onSurface = Color(0xFF191C1B),
    surfaceVariant = Color(0xFFE8ECEA),
    onSurfaceVariant = Color(0xFF5B6560),
    surfaceTint = Color.White,
    outline = Color(0xFF8A948F),
    outlineVariant = Color(0xFFE1E6E3),
    error = Color(0xFFB3261E),
    onError = Color.White
)

internal val DarkColors = darkColorScheme(
    primary = Color(0xFF8AD2B4),
    onPrimary = Color(0xFF053826),
    primaryContainer = Color(0xFF1E4638),
    onPrimaryContainer = Color(0xFFCDEBDD),
    secondary = Color(0xFFB5CBBF),
    onSecondary = Color(0xFF21352B),
    secondaryContainer = Color(0xFF2C3933),
    onSecondaryContainer = Color(0xFFD3E2DA),
    background = Color(0xFF101413),
    onBackground = Color(0xFFE1E5E3),
    surface = Color(0xFF1A1F1D),
    onSurface = Color(0xFFE1E5E3),
    surfaceVariant = Color(0xFF29302D),
    onSurfaceVariant = Color(0xFFA3AEA8),
    surfaceTint = Color(0xFF1A1F1D),
    outline = Color(0xFF727D77),
    outlineVariant = Color(0xFF2B3330),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410)
)
