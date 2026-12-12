package de.axelcypher.pons.sender.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.group
import androidx.compose.ui.unit.dp

/**
 * Liniensymbole im Stil der Latinum-Apps (24er-Raster, Strich 1.6, runde Enden), dieselben Pfade
 * wie in den Mockups. Eigene kleine Vektoren statt `material-icons-extended`.
 */
object PonsIcons {
    val Home = line("home", "M3 11 12 4l9 7v9a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1z")
    val Back = line("back", "M15 5l-7 7 7 7")
    val Forward = line("forward", "m9 6 6 6-6 6")
    val Refresh = line("refresh", "M20 11a8 8 0 0 0-14.9-3M4 4v4h4M4 13a8 8 0 0 0 14.9 3M20 20v-4h-4")
    val Star = line("star", STAR)
    /** Gemerkte Seite: Stern gefüllt (wie im Mockup, einziger gefüllter Zustand). */
    val StarFilled = line("star-filled", STAR, filled = true)
    val Tv = line("tv", "M4 5h16a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2z", "M8 21h8M7 2l5 3 5-3")
    val Cast = line("cast", "M2 8V6a2 2 0 0 1 2-2h16a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2h-6M2 12a9 9 0 0 1 8 8M2 16a5 5 0 0 1 4 4M2 20h.01")
    val Play = line("play", "M7 4v16l13-8z")
    val Pause = line("pause", "M8 5v14M16 5v14")
    val Stop = line("stop", "M7 6h10a1 1 0 0 1 1 1v10a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1z")
    val Download = line("download", "M12 4v11M7 10l5 5 5-5M5 20h14")
    val Settings = line(
        "settings",
        circle(12f, 12f, 3f),
        "M12 2.5v3M12 18.5v3M4.6 4.6l2.1 2.1M17.3 17.3l2.1 2.1M2.5 12h3M18.5 12h3M4.6 19.4l2.1-2.1M17.3 6.7l2.1-2.1",
    )
    val Wifi = line("wifi", "M5 12.5a10 10 0 0 1 14 0M8.5 16a5 5 0 0 1 7 0M12 19.5h.01")
    val Error = line("error", circle(12f, 12f, 9f), "M9 9l6 6M15 9l-6 6")
    val Ok = line("ok", circle(12f, 12f, 9f), "m8 12 3 3 5-6")

    /** App-Zeichen von Pons Cast (Tablet sendet an den Fernseher), Raster 56 ab 26/26. */
    val App: ImageVector = ImageVector.Builder("app", 24.dp, 24.dp, 56f, 56f).apply {
        group(translationX = -26f, translationY = -26f) {
            listOf(
                "M32.8,52.4H40.8A2.8,2.8 0 0 1 43.6,55.2V68.8A2.8,2.8 0 0 1 40.8,71.6H32.8A2.8,2.8 0 0 1 30,68.8V55.2A2.8,2.8 0 0 1 32.8,52.4Z",
                "M54.4,47.6H75.2A2.8,2.8 0 0 1 78,50.4V62.4A2.8,2.8 0 0 1 75.2,65.2H54.4A2.8,2.8 0 0 1 51.6,62.4V50.4A2.8,2.8 0 0 1 54.4,47.6Z",
                "M59.6,70.8L70,70.8",
            ).forEach { addStroke(it, APP_STROKE) }
            listOf(circle(37.2f, 44.4f, 2.4f), circle(45.6f, 38.4f, 2.4f), circle(55.6f, 37.6f, 2.4f)).forEach { dot ->
                addPath(pathData = addPathNodes(dot), fill = SolidColor(Color.White))
            }
        }
    }.build()
}

private const val STAR = "m12 3 2.8 5.7 6.2.9-4.5 4.4 1 6.2L12 17.3 6.5 20.2l1-6.2L3 9.6l6.2-.9z"
private const val STROKE = 1.6f
private const val APP_STROKE = 4.2f

private fun line(name: String, vararg paths: String, filled: Boolean = false): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        paths.forEach { addStroke(it, STROKE, filled) }
    }.build()

private fun ImageVector.Builder.addStroke(path: String, width: Float, filled: Boolean = false) {
    addPath(
        pathData = addPathNodes(path),
        fill = if (filled) SolidColor(Color.White) else null,
        stroke = SolidColor(Color.White),
        strokeLineWidth = width,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    )
}

/** Kreis als Pfad (zwei Halbbögen). */
private fun circle(cx: Float, cy: Float, r: Float): String =
    "M${cx - r},${cy}a$r,$r 0 1,0 ${2 * r},0a$r,$r 0 1,0 ${-2 * r},0"
