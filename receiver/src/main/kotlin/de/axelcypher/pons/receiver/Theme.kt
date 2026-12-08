package de.axelcypher.pons.receiver

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp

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

/** Schrift für den Fernseher: aus drei Metern lesbar, nichts unter 20 sp (docs/design.md). */
private val base = Typography()
private val TvTypography = Typography(
    displaySmall = base.displaySmall.copy(fontSize = 44.sp, lineHeight = 52.sp),
    headlineMedium = base.headlineMedium.copy(fontSize = 34.sp, lineHeight = 42.sp),
    headlineSmall = base.headlineSmall.copy(fontSize = 30.sp, lineHeight = 38.sp),
    titleLarge = base.titleLarge.copy(fontSize = 26.sp, lineHeight = 34.sp),
    titleMedium = base.titleMedium.copy(fontSize = 22.sp, lineHeight = 30.sp),
    bodyLarge = base.bodyLarge.copy(fontSize = 22.sp, lineHeight = 30.sp),
    bodyMedium = base.bodyMedium.copy(fontSize = 20.sp, lineHeight = 28.sp),
    labelLarge = base.labelLarge.copy(fontSize = 20.sp, lineHeight = 28.sp),
)

@Composable
fun PonsTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = PonsColors, typography = TvTypography, content = content)
}

