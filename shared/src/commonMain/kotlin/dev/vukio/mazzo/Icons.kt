package dev.vukio.mazzo

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Outline icons on a 24 x 24 grid, with a filled version for the selected tab. */
class MazzoIcon(private val path: String) {
    val outline = vector(fill = null)
    val filled = vector(fill = SolidColor(Color.Black))

    private fun vector(fill: SolidColor?) =
        ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(
                pathData = addPathNodes(path),
                fill = fill,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
            .build()
}

object MazzoIcons {
    val Collection = MazzoIcon("M4 7h10v14H4zM8 7V3h12v14h-6")
    val Decks = MazzoIcon("M7 4h10v5H7zM5 9h14v5H5zM3 14h18v6H3z")
    val Friends = MazzoIcon(
        "M9 11a3.5 3.5 0 1 0 0-7 3.5 3.5 0 0 0 0 7zM2.5 20c0-4 3-6 6.5-6s6.5 2 6.5 6z" +
            "M16 4.5a3.5 3.5 0 0 1 0 6.5M18 14.5c2 .8 3.5 2.5 3.5 5.5"
    )
    val Profile = MazzoIcon("M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM4 21c0-4.5 3.5-7 8-7s8 2.5 8 7z")
    val Plus = MazzoIcon("M12 5v14M5 12h14")
    val Minus = MazzoIcon("M5 12h14")
    val Info = MazzoIcon("M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM12 11v5M12 8v.01")
    val Warning = MazzoIcon("M12 4l9 16H3zM12 10v5M12 17.5v.01")
    val Edit = MazzoIcon("M4 20l1-4L16 5l3 3L8 19zM14 7l3 3")
    val Buy = MazzoIcon("M5 8h14l1 13H4zM8.5 11V7a3.5 3.5 0 0 1 7 0v4")
    val Check = MazzoIcon("M5 13l4 4L19 7")
    val Trait = MazzoIcon("M3 3h8l10 10-8 8L3 11zM7.5 7.5v.01")
    val Kept = MazzoIcon("M7 4h10v16l-5-4-5 4z")
    val Previous = MazzoIcon("M15 5l-7 7 7 7")
    val Next = MazzoIcon("M9 5l7 7-7 7")
    val More = MazzoIcon("M4.5 12a.5.5 0 1 0 1 0 .5.5 0 1 0-1 0zM11.5 12a.5.5 0 1 0 1 0 .5.5 0 1 0-1 0zM18.5 12a.5.5 0 1 0 1 0 .5.5 0 1 0-1 0z")
    val Export = MazzoIcon("M12 15V4M8 8l4-4 4 4M5 12v8h14v-8")
    val Browser = MazzoIcon("M14 4h6v6M20 4l-9 9M18 14v6H4V6h6")
    val Copy = MazzoIcon("M8 8h12v12H8zM4 16V4h12")
    val Close = MazzoIcon("M6 6l12 12M18 6L6 18")
}
