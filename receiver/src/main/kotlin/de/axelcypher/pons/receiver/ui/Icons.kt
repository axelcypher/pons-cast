package de.axelcypher.pons.receiver.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Liniensymbole im Lucide-Stil (24er-Raster, Strich 1.8, runde Enden), keine gefüllten Symbole.
 * Die Farbe setzt `Icon(tint = …)`; die Strichfarbe hier ist nur ein Platzhalter.
 */
object PonsIcons {
    private const val CIRCLE = "M3 12a9 9 0 1 0 18 0a9 9 0 1 0 -18 0z"

    val Plus = line("plus", "M12 5v14M5 12h14")
    val Edit = line("edit", "M4 20h4L19 9l-4-4L4 16z")
    val Check = line("check", "M5 12l5 5 9-10")
    val Tablet = line("tablet", "M6 3h12a2 2 0 0 1 2 2v14a2 2 0 0 1 -2 2H6a2 2 0 0 1 -2 -2V5a2 2 0 0 1 2 -2z", "M11 18h2")
    val Ok = line("ok", CIRCLE, "M8 12l3 3 5-6")
    val Info = line("info", CIRCLE, "M12 11v5M12 8h.01")
    val Warn = line("warn", "M12 3L2 20h20z", "M12 10v4M12 17h.01")
    val Error = line("err", CIRCLE, "M9 9l6 6M15 9l-6 6")
    val Play = line("play", "M7 4v16l13-8z")
    val Pause = line("pause", "M8 5v14M16 5v14")
    val Clock = line("clock", CIRCLE, "M12 7v5l3 2")
    val Stop = line("stop", "M7 6h10a1 1 0 0 1 1 1v10a1 1 0 0 1 -1 1H7a1 1 0 0 1 -1 -1V7a1 1 0 0 1 1 -1z")

    /** App-Zeichen P1 (Tablet sendet an den Fernseher), Raster 56 ab (26, 26) wie das App-Symbol. */
    val App: ImageVector = ImageVector.Builder("app", 24.dp, 24.dp, 56f, 56f).apply {
        val outline = listOf(
            "M32.8,52.4H40.8A2.8,2.8 0 0 1 43.6,55.2V68.8A2.8,2.8 0 0 1 40.8,71.6H32.8A2.8,2.8 0 0 1 30,68.8V55.2A2.8,2.8 0 0 1 32.8,52.4Z",
            "M54.4,47.6H75.2A2.8,2.8 0 0 1 78,50.4V62.4A2.8,2.8 0 0 1 75.2,65.2H54.4A2.8,2.8 0 0 1 51.6,62.4V50.4A2.8,2.8 0 0 1 54.4,47.6Z",
            "M59.6,70.8L70,70.8",
        )
        val dots = listOf(
            "M34.8,44.4A2.4,2.4 0 1 0 39.6,44.4A2.4,2.4 0 1 0 34.8,44.4Z",
            "M43.2,38.4A2.4,2.4 0 1 0 48,38.4A2.4,2.4 0 1 0 43.2,38.4Z",
            "M53.2,37.6A2.4,2.4 0 1 0 58,37.6A2.4,2.4 0 1 0 53.2,37.6Z",
        )
        addGroup(translationX = -26f, translationY = -26f)
        outline.forEach {
            addPath(
                pathData = addPathNodes(it),
                stroke = SolidColor(Color.White),
                strokeLineWidth = 3.6f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
        // Die drei Punkte (Funkwellen) sind im Original-Zeichen gefüllt.
        dots.forEach { addPath(pathData = addPathNodes(it), fill = SolidColor(Color.White)) }
        clearGroup()
    }.build()

    private fun line(name: String, vararg paths: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            paths.forEach {
                addPath(
                    pathData = addPathNodes(it),
                    stroke = SolidColor(Color.White),
                    strokeLineWidth = 1.8f,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()
}
