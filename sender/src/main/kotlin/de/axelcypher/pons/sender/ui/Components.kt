package de.axelcypher.pons.sender.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import de.axelcypher.pons.sender.PonsColors
import de.axelcypher.pons.sender.PonsDimens
import de.axelcypher.pons.sender.PonsType

/** Art eines Knopfs: weiß (Hauptaktion), Fläche mit Rand oder nur Text (Dialoge). */
enum class ButtonKind { PRIMARY, SECONDARY, GHOST }

/**
 * Knopf nach Latinum Glas: 40 hoch (Compose erweitert die Trefferfläche auf 48), Ecken 12,
 * Innenabstand 16, Symbol 18. Lange Texte brechen um, der Knopf wächst mit.
 */
@Composable
fun PonsButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.SECONDARY,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    iconSize: Dp = PonsDimens.ButtonIcon,
    horizontalPadding: Dp = PonsDimens.ButtonPadding,
) {
    val shape = RoundedCornerShape(PonsDimens.ControlCorner)
    val (fill, line, ink) = when (kind) {
        ButtonKind.PRIMARY -> Triple(PonsColors.Text, PonsColors.Text, PonsColors.Ink)
        ButtonKind.SECONDARY -> Triple(PonsColors.Surface8, PonsColors.FieldLine, PonsColors.Text)
        ButtonKind.GHOST -> Triple(Color.Transparent, Color.Transparent, PonsColors.Text)
    }
    Row(
        modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = PonsDimens.Button)
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
            .clip(shape)
            .background(fill)
            .border(1.dp, line, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(PaddingValues(horizontal = horizontalPadding, vertical = 6.dp)),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let { Icon(it, contentDescription = null, tint = ink, modifier = Modifier.size(iconSize)) }
        Text(
            text,
            style = PonsType.Button.copy(fontWeight = if (kind == ButtonKind.SECONDARY) FontWeight.Medium else FontWeight.SemiBold),
            color = ink,
            textAlign = TextAlign.Center,
        )
    }
}

/** Symbolknopf 40 × 40, Symbol 22; ausgeschaltet grau. */
@Composable
fun PonsIconButton(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Box(
        modifier
            .minimumInteractiveComponentSize()
            .size(PonsDimens.IconButton)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = if (enabled) PonsColors.Text else PonsColors.Off, modifier = Modifier.size(PonsDimens.Icon))
    }
}

/** Karte: Fläche 4 %, Rand 8 %, Ecken 16; [highlight] hebt sie hervor (8 %, Rand 20 %). */
@Composable
fun Panel(modifier: Modifier = Modifier, highlight: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(PonsDimens.CardCorner)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (highlight) PonsColors.Surface8 else PonsColors.Surface4)
            .border(1.dp, if (highlight) PonsColors.LineStrong else PonsColors.Divider, shape)
            .padding(PonsDimens.CardPadding),
        verticalArrangement = Arrangement.spacedBy(PonsDimens.Gap),
        content = content,
    )
}

/** Art eines Hinweisbanners; die Farben sind die gedämpften Statusfarben. */
enum class Tone(val color: Color, val icon: ImageVector) {
    OK(PonsColors.Ok, PonsIcons.Ok),
    ERROR(PonsColors.Error, PonsIcons.Error),
}

/** Banner mit 12 % Fläche und 30 % Rand der Statusfarbe, z. B. für Fehler. */
@Composable
fun Banner(text: String, modifier: Modifier = Modifier, tone: Tone = Tone.ERROR) {
    val shape = RoundedCornerShape(PonsDimens.ControlCorner)
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(tone.color.copy(alpha = 0.12f))
            .border(1.dp, tone.color.copy(alpha = 0.30f), shape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(PonsDimens.Gap),
    ) {
        Icon(tone.icon, contentDescription = null, tint = tone.color, modifier = Modifier.size(PonsDimens.ButtonIcon))
        Text(text, style = PonsType.Small, modifier = Modifier.weight(1f))
    }
}

@Composable
fun PageTitle(text: String) {
    Text(text, style = PonsType.PageTitle)
}

@Composable
fun CardTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = PonsType.CardTitle, modifier = modifier)
}

@Composable
fun SubText(text: String, modifier: Modifier = Modifier, color: Color = PonsColors.Muted) {
    Text(text, style = PonsType.Small, color = color, modifier = modifier)
}

/** Abschnittskopf: Symbol 16 und Text 12/600, gedämpft. */
@Composable
fun SectionHeader(text: String, icon: ImageVector) {
    Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, contentDescription = null, tint = PonsColors.Muted, modifier = Modifier.size(PonsDimens.SmallIcon))
        Text(text, style = PonsType.Section, color = PonsColors.Muted)
    }
}

/** Kleiner Punkt für einen Zustand. */
@Composable
fun StatusDot(color: Color) {
    Box(Modifier.size(PonsDimens.StatusDot).clip(CircleShape).background(color))
}

/** Kleines Etikett mit Statusfarbe (z. B. „wird benutzt“). */
@Composable
fun Badge(text: String, color: Color) {
    Text(
        text,
        style = PonsType.Badge,
        color = color,
        modifier = Modifier
            .border(1.dp, color.copy(alpha = 0.33f), RoundedCornerShape(10.dp))
            .padding(horizontal = 9.dp, vertical = 1.dp),
    )
}

/** Fortschrittsbalken 6 hoch, weiß auf 14 %; ohne [progress] läuft er unbestimmt. */
@Composable
fun ProgressBar(modifier: Modifier = Modifier, progress: (() -> Float)? = null) {
    val m = modifier.fillMaxWidth().height(PonsDimens.ProgressBar)
    if (progress == null) {
        LinearProgressIndicator(m, color = PonsColors.Text, trackColor = PonsColors.FieldLine, strokeCap = StrokeCap.Round, gapSize = 0.dp)
    } else {
        LinearProgressIndicator(
            progress = progress,
            modifier = m,
            color = PonsColors.Text,
            trackColor = PonsColors.FieldLine,
            strokeCap = StrokeCap.Round,
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
    }
}

/** Ladekreis 22, Strich 3. */
@Composable
fun Spinner() {
    CircularProgressIndicator(
        Modifier.size(22.dp),
        color = PonsColors.Text,
        strokeWidth = 3.dp,
        trackColor = PonsColors.Text.copy(alpha = 0.18f),
    )
}

/**
 * Inhalt einer Seite (Fernseher, Fernbedienung): rollbar, Seitenrand 16, auf dem Tablet mittig
 * und höchstens [PonsDimens.ContentMaxWidth] breit. Die Spalte ist mindestens so hoch wie der
 * Bildschirm, damit ein `weight`-Abstand Knöpfe nach unten schieben kann.
 */
@Composable
fun PageColumn(gap: Dp = PonsDimens.Gap, content: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val minHeight = maxHeight
        Column(
            Modifier
                .widthIn(max = PonsDimens.ContentMaxWidth)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = minHeight)
                .padding(start = PonsDimens.PageMargin, end = PonsDimens.PageMargin, top = 8.dp, bottom = PonsDimens.PageMargin),
            verticalArrangement = Arrangement.spacedBy(gap),
            content = content,
        )
    }
}

/**
 * Dialog nach Latinum Glas: Fläche #0C0C0C 95 %, Ecken 20, Innenabstand 24, Textknöpfe rechts
 * ([buttons], z. B. [DialogButton]).
 */
@Composable
fun PonsDialog(
    onDismiss: () -> Unit,
    title: String?,
    buttons: @Composable RowScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val shape = RoundedCornerShape(PonsDimens.DialogCorner)
        Column(
            Modifier
                .padding(horizontal = 24.dp)
                .widthIn(max = PonsDimens.ContentMaxWidth)
                .fillMaxWidth()
                .clip(shape)
                .background(PonsColors.Sheet)
                .border(1.dp, PonsColors.Divider, shape)
                .padding(PonsDimens.DialogPadding),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            title?.let { CardTitle(it) }
            // Lange Inhalte (z. B. viele Videos zur Auswahl) rollen, die Knöpfe bleiben sichtbar.
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                content = content,
            )
            Row(
                Modifier.fillMaxWidth().offset(x = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                content = buttons,
            )
        }
    }
}

/** Textknopf in Dialogen. */
@Composable
fun DialogButton(text: String, onClick: () -> Unit) {
    PonsButton(text, onClick, kind = ButtonKind.GHOST, horizontalPadding = 12.dp)
}

private const val DISABLED_ALPHA = 0.45f

/** Zeit als m:ss bzw. h:mm:ss. */
fun formatTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "$h:${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}" else "$m:${s.toString().padStart(2, '0')}"
}
