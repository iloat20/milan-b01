package com.milan.b01.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val MilanBackground = Color(0xFF0B0C0E)
val MilanSurface = Color(0xFF15171A)
val MilanBorder = Color(0xFF262A30)
val MilanPrimary = Color(0xFF4C8DFF)
val MilanSuccess = Color(0xFF3DDC97)
val MilanWarning = Color(0xFFF5A524)
val MilanError = Color(0xFFFF5A5F)
val MilanText = Color(0xFFF5F7FA)
val MilanSecondary = Color(0xFF9AA3AF)

private val MilanColors = darkColorScheme(
    primary = MilanPrimary,
    onPrimary = Color.White,
    background = MilanBackground,
    onBackground = MilanText,
    surface = MilanSurface,
    onSurface = MilanText,
    error = MilanError,
    onError = Color.White,
)

@Composable
fun MilanTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = MilanColors, content = content)
}
