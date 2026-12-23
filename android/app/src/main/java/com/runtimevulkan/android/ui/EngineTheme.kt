package com.runtimevulkan.android.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val EngineColors = darkColorScheme(
    primary = Color(0xFF79D8C5),
    onPrimary = Color(0xFF10211E),
    secondary = Color(0xFF9BBCE8),
    onSecondary = Color(0xFF172437),
    tertiary = Color(0xFFE4B878),
    background = Color(0xFF14171B),
    onBackground = Color(0xFFE7EBEE),
    surface = Color(0xFF1D2328),
    onSurface = Color(0xFFE7EBEE),
    surfaceVariant = Color(0xFF293138),
    onSurfaceVariant = Color(0xFFBBC5CC),
    outline = Color(0xFF47535C),
    error = Color(0xFFFF8A83),
)

@Composable
fun EngineTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = EngineColors,
        typography = MaterialTheme.typography,
        content = content,
    )
}
