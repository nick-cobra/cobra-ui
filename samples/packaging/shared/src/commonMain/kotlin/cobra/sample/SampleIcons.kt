package cobra.sample

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import cobra.ui.NativeIcon

/** The app chooses an SF Symbol for iOS and an image for Android. Most apps take the image from an icon library. */
internal object SampleIcons {
    val Share = icon("square.and.arrow.up", "M12,15 V3 M7,8 L12,3 L17,8 M5,12 V21 H19 V12")
    val Send = icon("paperplane", "M3,11 L21,3 L14,21 L11,13 Z M11,13 L21,3")
    val Edit = icon("pencil", "M4,20 L5,15 L16,4 L20,8 L9,19 Z M13,7 L17,11")
    val Delete = icon("trash", "M4,6 H20 M9,6 V3 H15 V6 M6,6 L7,21 H17 L18,6 M10,10 V17 M14,10 V17")
    val List = icon("list.bullet", "M9,6 H21 M9,12 H21 M9,18 H21 M4,6 H4.1 M4,12 H4.1 M4,18 H4.1")
    val Letters = icon("textformat", "M3,19 L8,5 L13,19 M5,14 H11 M20,12 V19 M20,15.5 A2.5,3.5 0 1,1 15,15.5 A2.5,3.5 0 1,1 20,15.5")
    val Person = icon("person.crop.circle", "M12,12 A4,4 0 1,0 12,4 A4,4 0 1,0 12,12 M5,20 C5,16.5 8,14.5 12,14.5 C16,14.5 19,16.5 19,20")
    val Globe = icon("globe", "M12,3 A9,9 0 1,0 12,21 A9,9 0 1,0 12,3 M3.6,9 H20.4 M3.6,15 H20.4 M12,3 C9,7 9,17 12,21 C15,17 15,7 12,3")
    val Bell = icon("bell", "M18,16 V11 A6,6 0 1,0 6,11 V16 L4,18 H20 Z M10,20 A2,2 0 0,0 14,20")

    private fun icon(symbol: String, path: String) = NativeIcon(
        symbol = symbol,
        image = ImageVector.Builder(symbol, 24.dp, 24.dp, 24f, 24f).addPath(
            pathData = addPathNodes(path),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ).build(),
    )
}
