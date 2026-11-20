package com.photoswipe.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val KeepGreen = Color(0xFF2ECC71)
val ArchiveRed = Color(0xFFFF4D67)

private val colors = darkColorScheme(
    primary = Color(0xFFFF6B81),
    onPrimary = Color.White,
    secondary = KeepGreen,
    background = Color(0xFF111114),
    surface = Color(0xFF1B1B20),
    surfaceVariant = Color(0xFF26262D),
)

@Composable
fun PhotoSwipeTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, content = content)
}

/** "2023-05-01T12:34:56Z" → "2023-05-01" */
fun formatDate(createTime: String?): String = createTime?.take(10) ?: "sin fecha"
