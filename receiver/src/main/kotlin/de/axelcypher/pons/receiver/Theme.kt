package de.axelcypher.pons.receiver

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Latinum-Farben (docs/design.md): dunkle Flächen, Akzent #7c5cff. */
private val PonsColors = darkColorScheme(
    primary = Color(0xFF7C5CFF),
    onPrimary = Color.White,
    background = Color(0xFF0F0F14),
    onBackground = Color(0xFFECECF1),
    surface = Color(0xFF17171F),
    onSurface = Color(0xFFECECF1),
    onSurfaceVariant = Color(0xFFA0A0B2),
)

@Composable
fun PonsTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = PonsColors, content = content)
}
