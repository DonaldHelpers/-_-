package com.monoplayer.presentation

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Dark = darkColorScheme(
    primary = Color(0xFFF4F4F2),
    onPrimary = Color(0xFF111111),
    background = Color(0xFF0E0E0F),
    onBackground = Color(0xFFF4F4F2),
    surface = Color(0xFF0E0E0F),
    onSurface = Color(0xFFF4F4F2),
    surfaceVariant = Color(0xFF232325),
    onSurfaceVariant = Color(0xFFA2A2A6),
    surfaceContainer = Color(0xFF19191B),
    surfaceContainerHigh = Color(0xFF202023),
    surfaceContainerHighest = Color(0xFF2A2A2D),
    secondaryContainer = Color(0xFF2A2A2D),
    onSecondaryContainer = Color(0xFFF4F4F2)
)

private val Light = lightColorScheme(
    primary = Color(0xFF151515),
    onPrimary = Color(0xFFFFFFFF),
    background = Color(0xFFF7F7F5),
    onBackground = Color(0xFF151515),
    surface = Color(0xFFF7F7F5),
    onSurface = Color(0xFF151515),
    surfaceVariant = Color(0xFFE6E6E3),
    onSurfaceVariant = Color(0xFF66666A),
    surfaceContainer = Color(0xFFEDEDEA),
    surfaceContainerHigh = Color(0xFFE9E9E6),
    surfaceContainerHighest = Color(0xFFE2E2DF),
    secondaryContainer = Color(0xFFE2E2DF),
    onSecondaryContainer = Color(0xFF151515)
)

@Composable
fun MonoTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}
