package de.axelcypher.pons.receiver.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.axelcypher.pons.receiver.PonsColors
import de.axelcypher.pons.receiver.PonsFocus
import de.axelcypher.pons.receiver.PonsShapes
import de.axelcypher.pons.receiver.PonsSizes
import de.axelcypher.pons.receiver.PonsType
import de.axelcypher.pons.receiver.R
import de.axelcypher.pons.receiver.Tone

/** Vollbild-Hintergrund (Nebula, schon unscharf und abgedunkelt) für Startbildschirm und Panels. */
@Composable
fun Backdrop(content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(PonsColors.Base)) {
        Image(
            painter = painterResource(R.drawable.tv_background),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        content()
    }
}

/** Karte des Startbildschirms: Weiß 5 % mit Rand 9 %, Ecken 12. */
fun Modifier.panel(): Modifier =
    background(PonsColors.Panel, PonsShapes.Control).border(1.dp, PonsColors.PanelBorder, PonsShapes.Control)

/** Fokusrahmen: 3 px Weiß mit 3 px Abstand außerhalb des Elements. */
fun Modifier.focusRing(visible: Boolean): Modifier =
    drawBehind {
        if (visible) {
            val stroke = PonsFocus.RingWidth.toPx()
            val inset = PonsFocus.RingGap.toPx() + stroke / 2
            drawRoundRect(
                color = PonsFocus.Ring,
                topLeft = Offset(-inset, -inset),
                size = Size(size.width + 2 * inset, size.height + 2 * inset),
                cornerRadius = CornerRadius(12.dp.toPx() + inset),
                style = Stroke(stroke),
            )
        }
    }

/**
 * Knopf für die Fernbedienung, 48 hoch. Nicht fokussiert: Weiß 8 % mit Rand 14 % (primär 16 % mit
 * Rand 45 %); fokussiert: weiße Fläche, dunkle Schrift und Fokusrahmen.
 */
@Composable
fun TvButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = PonsShapes.Control
    val fill = when {
        focused -> PonsFocus.Fill
        primary -> PonsColors.FillStrong
        else -> PonsColors.Fill
    }
    val border = when {
        focused -> PonsFocus.Fill
        primary -> PonsColors.PrimaryBorder
        else -> PonsColors.FillBorder
    }
    val content = when {
        focused -> PonsFocus.Content
        enabled -> PonsColors.Text
        else -> PonsColors.Off
    }
    Row(
        modifier = modifier
            .focusRing(focused)
            .onFocusChanged { focused = it.isFocused }
            .height(PonsSizes.ControlHeight)
            .background(fill, shape)
            .border(if (primary && !focused) 1.5.dp else 1.dp, border, shape)
            .clickable(enabled = enabled, interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(PonsSizes.Icon))
        Text(text, style = if (focused) PonsType.ButtonFocused else PonsType.Button, color = content, maxLines = 1)
    }
}

/** Symbol je Statusfarbe. */
val Tone.icon: ImageVector
    get() = when (this) {
        Tone.OK -> PonsIcons.Ok
        Tone.INFO -> PonsIcons.Info
        Tone.WARN -> PonsIcons.Warn
        Tone.ERROR -> PonsIcons.Error
    }

/** Hinweisleiste über die volle Breite: 12 % Fläche und 30 % Rand der Statusfarbe, Symbol links. */
@Composable
fun TvBanner(tone: Tone, text: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(tone.fill, PonsShapes.Control)
            .border(1.dp, tone.border, PonsShapes.Control)
            .padding(start = 18.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(tone.icon, contentDescription = null, tint = tone.color, modifier = Modifier.size(PonsSizes.BannerIcon))
        Text(text, style = PonsType.Text, color = PonsColors.Text, modifier = Modifier.weight(1f))
        if (action != null) TvButton(action, onClick = onAction)
    }
}

/** Kurze Meldung unten in der Mitte (#0C0C0C 95 %), ersetzt den System-Toast im selben Look. */
@Composable
fun BoxScope.TvToast(text: String) {
    Text(
        text,
        style = PonsType.Text,
        color = PonsColors.Text,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(start = PonsSizes.EdgeX, end = PonsSizes.EdgeX, bottom = 28.dp)
            .background(PonsColors.Sheet, PonsShapes.Control)
            .border(1.dp, PonsColors.Line, PonsShapes.Control)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    )
}
