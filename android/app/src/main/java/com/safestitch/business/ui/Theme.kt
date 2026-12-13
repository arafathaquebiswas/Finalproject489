package com.safestitch.business.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// ========================================================================
// THEME START
// Colours of the app.
// ========================================================================

private val Navy = Color(0xFF1F4E79)

private val Light = lightColorScheme(
    primary = Navy,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD3E4F5),
    onPrimaryContainer = Color(0xFF0B2740),
    secondary = Color(0xFF3B6E5A),
    secondaryContainer = Color(0xFFD5EBDF),
    tertiary = Color(0xFF8A5A00),
    tertiaryContainer = Color(0xFFFFE3B3),
    error = Color(0xFFB3261E),
    errorContainer = Color(0xFFF9DEDC),
    background = Color(0xFFF8FAFC),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFE6EBF0),
    outline = Color(0xFF73808C),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFA3C9EE),
    onPrimary = Color(0xFF0B2740),
    primaryContainer = Color(0xFF15395A),
    onPrimaryContainer = Color(0xFFD3E4F5),
    secondary = Color(0xFFA9D2BE),
    secondaryContainer = Color(0xFF244F3F),
    tertiary = Color(0xFFF2C27A),
    tertiaryContainer = Color(0xFF5A3D00),
    error = Color(0xFFF2B8B5),
    errorContainer = Color(0xFF8C1D18),
)

/** Status colours used by chips: a meaning never relies on colour alone, the chip has text too. */
object StatusColors {
    val good = Color(0xFF2E7D32)
    val warn = Color(0xFFB26A00)
    val bad = Color(0xFFC62828)
    val info = Color(0xFF1F4E79)
    val muted = Color(0xFF6B7785)
}

@Composable
fun SafeStitchTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}

// ========================================================================
// THEME END
// ========================================================================
