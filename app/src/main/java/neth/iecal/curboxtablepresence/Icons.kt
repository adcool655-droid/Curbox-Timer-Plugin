package neth.iecal.curboxtablepresence

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** Single-colour icons. Icon() tints them. */
private fun icon(name: String, lines: String = "", solid: String = "", width: Float = 2f): ImageVector {
    val builder = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
    if (solid.isNotEmpty()) builder.addPath(PathParser().parsePathString(solid).toNodes(), fill = SolidColor(Color.White))
    if (lines.isNotEmpty()) builder.addPath(PathParser().parsePathString(lines).toNodes(), stroke = SolidColor(Color.White),
        strokeLineWidth = width, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
    return builder.build()
}

private const val BOOK = "M12,6C10,4.5 7,4 3,4.5V18.5C7,18 10,18.5 12,20C14,18.5 17,18 21,18.5V4.5C17,4 14,4.5 12,6V20"

val clockIcon = icon("clock", lines = "M21,12a9,9 0,1 1,-18 0a9,9 0,1 1,18 0z M12,7v5l3.5,2")
val settingsIcon = icon("settings", lines = "M18,12a6,6 0,1 1,-12 0a6,6 0,1 1,12 0z M14.5,12a2.5,2.5 0,1 1,-5 0a2.5,2.5 0,1 1,5 0z M12,2v4 M12,18v4 M2,12h4 M18,12h4 M4.9,4.9l2.9,2.9 M16.2,16.2l2.9,2.9 M4.9,19.1l2.9,-2.9 M16.2,7.8l2.9,-2.9")
val bookIcon = icon("book", lines = BOOK)
val bookOffIcon = icon("book_off", lines = "$BOOK M3,2L21,22")
val thumbIcon = icon("thumb", solid = "M1,21h4V9H1v12zM23,10c0,-1.1 -0.9,-2 -2,-2h-6.31l0.95,-4.57 0.03,-0.32c0,-0.41 -0.17,-0.79 -0.44,-1.06L14.17,1 7.59,7.59C7.22,7.95 7,8.45 7,9v10c0,1.1 0.9,2 2,2h9c0.83,0 1.54,-0.5 1.84,-1.22l3.02,-7.05c0.09,-0.23 0.14,-0.47 0.14,-0.73v-2z")
val palmIcon = icon("palm", width = 2.4f, lines = "M8,12V5.5 M11,11V3.5 M14,11V4.5 M17,12V6.5",
    solid = "M6.8,11H18.2V15C18.2,19 15.7,22 12.2,22C9.500,22 8,20.5 6.4,18L3.6,13.8C3,12.8 4.4,11.6 5.4,12.5L6.8,14Z")
