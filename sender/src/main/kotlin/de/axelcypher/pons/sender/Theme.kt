package de.axelcypher.pons.sender

import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Farben von „Latinum Glas“ (docs/design.md): Weiß ist der einzige Akzent, Flächen sind Weiß mit
 * wenig Deckkraft über dem Schleier, Statusfarben gedämpft.
 */
object PonsColors {
    /** Text und Akzent (primärer Knopf, Fokus, Schieberegler). */
    val Text = Color(0xFFF2F2F2)
    val Muted = Color(0xFFA6A6A6)
    val Faint = Color(0xFF8B8B8B)
    /** Ausgeschaltete Symbole. */
    val Off = Color(0xFF6F6F6F)
    /** Schrift auf weißem Knopf, Grundton des Schleiers. */
    val Ink = Color(0xFF161616)

    val Surface4 = Color.White.copy(alpha = 0.04f)
    val Surface8 = Color.White.copy(alpha = 0.08f)
    val Surface12 = Color.White.copy(alpha = 0.12f)
    val Surface16 = Color.White.copy(alpha = 0.16f)

    /** Rand von Karten und Trennlinien. */
    val Divider = Color.White.copy(alpha = 0.08f)
    val Line = Color.White.copy(alpha = 0.10f)
    /** Rand von Knöpfen und Eingabefeldern. */
    val FieldLine = Color.White.copy(alpha = 0.14f)
    /** Rand hervorgehobener Karten. */
    val LineStrong = Color.White.copy(alpha = 0.20f)
    /** Rand der leeren PIN-Felder. */
    val PinLine = Color.White.copy(alpha = 0.30f)
    /** Markierter Text im Adressfeld. */
    val Selection = Color.White.copy(alpha = 0.28f)

    /** Menüs, Dialoge, Blätter. */
    val Sheet = Color(0xFF0C0C0C).copy(alpha = 0.95f)

    val Ok = Color(0xFF7FBF8F)
    val Info = Color(0xFF8FA8C8)
    val Warn = Color(0xFFD6B25E)
    val Error = Color(0xFFE07A7A)

    /**
     * Schleier über dem Hintergrundbild: 88 %. Ob die Unschärfe hinter dem Fenster ohne
     * `windowIsTranslucent` sichtbar wird, ist am Gerät noch nicht bestätigt; bis dahin bleibt der
     * Schleier dicht, damit der Text auch auf hellen Bildern lesbar ist (docs/sender.md).
     */
    val Veil = Ink.copy(alpha = 0.88f)
}

/** Größen in dp (docs/design.md, Abschnitt Android). */
object PonsDimens {
    val Button = 40.dp
    val ButtonPadding = 16.dp
    val ButtonIcon = 18.dp
    val IconButton = 40.dp
    val Icon = 22.dp
    val SmallIcon = 16.dp
    val Field = 40.dp
    val FieldWithLabel = 48.dp
    val ControlCorner = 12.dp
    val CardCorner = 16.dp
    val DialogCorner = 20.dp
    val CardPadding = 16.dp
    val DialogPadding = 24.dp
    val Gap = 12.dp
    val PageMargin = 16.dp
    val Tile = 72.dp
    val TileMinWidth = 170.dp
    val PinWidth = 40.dp
    val PinHeight = 48.dp
    val PinCorner = 10.dp
    val ProgressBar = 6.dp
    val PageProgress = 3.dp
    val StatusDot = 8.dp
    /** Inhalt von Fernseher und Fernbedienung auf dem Tablet. */
    val ContentMaxWidth = 560.dp
    /** Unschärfe hinter dem Fenster (ab Android 12). */
    val BackdropBlur = 48.dp
    /** Ab dieser Breite zeigt die Leiste alles in einer Zeile (Tablet). */
    val WideLayout = 600.dp
}

/** Schriften in sp, Roboto (Systemschrift). */
object PonsType {
    private fun style(size: Int, weight: FontWeight = FontWeight.Normal, line: Float = 1.4f) =
        TextStyle(fontFamily = FontFamily.Default, fontSize = size.sp, fontWeight = weight, lineHeight = (size * line).sp)

    val Body = style(15, line = 1.45f)
    val Small = style(13, line = 1.45f)
    val Button = style(14, FontWeight.Medium, 1.3f)
    val CardTitle = style(15, FontWeight.SemiBold)
    val PageTitle = style(20, FontWeight.SemiBold, 1.3f)
    val Section = style(12, FontWeight.SemiBold)
    val Pin = style(22, FontWeight.Medium, 1.2f)
    val Badge = style(12, line = 1.4f)
}

private val PonsScheme = darkColorScheme(
    primary = PonsColors.Text,
    onPrimary = PonsColors.Ink,
    secondary = PonsColors.Text,
    onSecondary = PonsColors.Ink,
    background = Color.Transparent,
    onBackground = PonsColors.Text,
    surface = PonsColors.Sheet,
    onSurface = PonsColors.Text,
    surfaceVariant = PonsColors.Surface8,
    onSurfaceVariant = PonsColors.Muted,
    surfaceContainerHigh = PonsColors.Sheet,
    surfaceTint = Color.Transparent,
    outline = PonsColors.FieldLine,
    outlineVariant = PonsColors.Line,
    error = PonsColors.Error,
)

private val PonsTypography = Typography(
    bodyLarge = PonsType.Body,
    bodyMedium = PonsType.Small,
    labelLarge = PonsType.Button,
    labelSmall = PonsType.Section,
    titleMedium = PonsType.CardTitle,
    titleLarge = PonsType.PageTitle,
)

@Composable
fun PonsTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = PonsScheme, typography = PonsTypography) {
        CompositionLocalProvider(
            LocalContentColor provides PonsColors.Text,
            LocalTextStyle provides PonsType.Body,
            LocalTextSelectionColors provides TextSelectionColors(handleColor = PonsColors.Text, backgroundColor = PonsColors.Selection),
            content = content,
        )
    }
}
