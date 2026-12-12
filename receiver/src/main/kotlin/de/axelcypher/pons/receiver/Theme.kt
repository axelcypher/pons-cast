package de.axelcypher.pons.receiver

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Farben „Latinum Glas“ (docs/design.md): Weiß ist der einzige Akzent, Flächen sind Weiß mit
 * geringer Deckkraft über dem Hintergrundbild, Status gedämpft.
 */
object PonsColors {
    val Text = Color(0xFFF2F2F2)
    val Muted = Color(0xFFA6A6A6)
    val Faint = Color(0xFF8B8B8B)
    val Off = Color(0xFF6F6F6F)

    /** Schrift auf weißen Flächen (Fokus, primärer Knopf). */
    val Ink = Color(0xFF161616)
    val Base = Color(0xFF161616)
    val Player = Color.Black

    val Fill = Color.White.copy(alpha = 0.08f)
    val FillStrong = Color.White.copy(alpha = 0.16f)
    val FillBorder = Color.White.copy(alpha = 0.14f)
    val PrimaryBorder = Color.White.copy(alpha = 0.45f)

    /** Karten des Startbildschirms (TV: etwas dichter als die 4 % am Handy, Rand 9 %). */
    val Panel = Color.White.copy(alpha = 0.05f)
    val PanelBorder = Color.White.copy(alpha = 0.09f)
    val Line = Color.White.copy(alpha = 0.10f)

    /** Meldungen, Menüs, Dialoge: #0C0C0C mit 95 %. */
    val Sheet = Color(0xF20C0C0C)

    val Ok = Color(0xFF7FBF8F)
    val Info = Color(0xFF8FA8C8)
    val Warn = Color(0xFFD6B25E)
    val Error = Color(0xFFE07A7A)

    /** Verlauf der Player-Einblendung (#0C0C0C von 0 auf 92 %). */
    val OverlayEnd = Color(0xEB0C0C0C)
    val Track = Color.White.copy(alpha = 0.18f)
    val KeyBorder = Color.White.copy(alpha = 0.35f)
}

/** Statusfarben; Banner nutzen 12 % Fläche und 30 % Rand der Farbe. */
enum class Tone(val color: Color) {
    OK(PonsColors.Ok),
    INFO(PonsColors.Info),
    WARN(PonsColors.Warn),
    ERROR(PonsColors.Error),
    ;

    val fill get() = color.copy(alpha = 0.12f)
    val border get() = color.copy(alpha = 0.30f)
}

/** TV-Stufe (10-Fuß): Text 20, Titel 28/600, nichts kleiner als 18. */
object PonsType {
    private val family = FontFamily.Default
    val Text = TextStyle(fontFamily = family, fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.Normal)
    val TextStrong = Text.copy(fontWeight = FontWeight.SemiBold)
    val Title = TextStyle(fontFamily = family, fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold)
    val Button = Text.copy(fontWeight = FontWeight.Medium)
    val ButtonFocused = Text.copy(fontWeight = FontWeight.SemiBold)
    val Key = TextStyle(fontFamily = family, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold)
    val Pin = TextStyle(fontFamily = family, fontSize = 96.sp, lineHeight = 110.sp, fontWeight = FontWeight.Bold, letterSpacing = 8.sp)
}

/** Formen und Maße (docs/design.md, Abschnitt TV). */
object PonsShapes {
    val Control = RoundedCornerShape(12.dp)
    val Key = RoundedCornerShape(8.dp)
    val Track = RoundedCornerShape(3.dp)
}

object PonsSizes {
    /** Fokussierbare Elemente. */
    val ControlHeight = 48.dp
    val FieldHeight = 56.dp
    val Icon = 24.dp
    val BannerIcon = 26.dp

    /** Bildrand gegen Overscan. */
    val EdgeX = 48.dp
    val EdgeY = 32.dp
}

/** Fokus: weiße Fläche mit dunkler Schrift und 3 px weißem Rahmen mit 3 px Abstand. */
object PonsFocus {
    val Fill = PonsColors.Text
    val Content = PonsColors.Ink
    val Ring = PonsColors.Text
    val RingWidth = 3.dp
    val RingGap = 3.dp
}

private val ColorScheme = darkColorScheme(
    primary = PonsColors.Text,
    onPrimary = PonsColors.Ink,
    secondary = PonsColors.Muted,
    onSecondary = PonsColors.Ink,
    background = PonsColors.Base,
    onBackground = PonsColors.Text,
    surface = PonsColors.Base,
    onSurface = PonsColors.Text,
    surfaceVariant = PonsColors.Fill,
    onSurfaceVariant = PonsColors.Muted,
    outline = PonsColors.FillBorder,
    error = PonsColors.Error,
)

private val TvTypography = Typography(
    titleLarge = PonsType.Title,
    titleMedium = PonsType.TextStrong,
    bodyLarge = PonsType.Text,
    bodyMedium = PonsType.Text,
    labelLarge = PonsType.Button,
)

@Composable
fun PonsTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = ColorScheme, typography = TvTypography, content = content)
}
