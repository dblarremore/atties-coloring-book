package com.hayesbh.averyscoloringbook.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val ColoringBookColors = lightColorScheme(
    primary = Color(0xFF6750A4),
    onPrimary = Color.White,
    secondary = Color(0xFFFF6B6B),
    onSecondary = Color(0xFF391111),
    tertiary = Color(0xFF008C82),
    background = Color(0xFFFFF8EF),
    onBackground = Color(0xFF29242F),
    surface = Color(0xFFFFFBFF),
    onSurface = Color(0xFF29242F),
    surfaceVariant = Color(0xFFF1E8F7),
)

@Composable
fun AverysColoringBookTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ColoringBookColors,
        content = content,
    )
}

