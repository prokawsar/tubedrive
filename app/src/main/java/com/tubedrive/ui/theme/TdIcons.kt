package com.tubedrive.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** The design's 24-unit stroke icons, built from the same SVG paths. Tint with Icon(tint = …). */
object TdIcons {
    val ExternalLink by lazy { icon("M14 4h6v6M20 4l-9 9M18 14v5a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1h5") }
    val Info by lazy { icon(circle(12f, 12f, 10f), "M12 16v-4M12 8h.01") }
    val Warning by lazy { icon("M10.3 3.9 1.8 18a2 2 0 0 0 1.7 3h17a2 2 0 0 0 1.7-3L13.7 3.9a2 2 0 0 0-3.4 0zM12 9v4M12 17h.01") }
    val AlertCircle by lazy { icon(circle(12f, 12f, 10f), "M12 7v6M12 17h.01") }
    val CheckCircle by lazy { icon(circle(12f, 12f, 10f), "M8 12.5l2.5 2.5L16 9.5") }
    val Check by lazy { icon("M5 12.5l4.5 4.5L19 7.5", width = 2.4f) }
    val Upload by lazy { icon("M12 15V4M7 9l5-5 5 5M5 20h14", width = 2.2f) }
    val Wifi by lazy { icon("M2 9a15 15 0 0 1 20 0M5 12.5a10 10 0 0 1 14 0M8.5 16a5 5 0 0 1 7 0M12 19.5h.01", width = 2.2f) }
    val Pause by lazy { icon("M9 5v14M15 5v14", width = 2.2f) }
    val Clock by lazy { icon(circle(12f, 12f, 10f), "M12 7v5l3 2") }
    val Settings by lazy {
        icon(
            "M12.22 2h-.44a2 2 0 0 0-2 2v.18a2 2 0 0 1-1 1.73l-.43.25a2 2 0 0 1-2 0l-.15-.08a2 2 0 0 0-2.73.73l-.22.38a2 2 0 0 0 .73 2.73l.15.1a2 2 0 0 1 1 1.72v.51a2 2 0 0 1-1 1.74l-.15.09a2 2 0 0 0-.73 2.73l.22.38a2 2 0 0 0 2.73.73l.15-.08a2 2 0 0 1 2 0l.43.25a2 2 0 0 1 1 1.73V20a2 2 0 0 0 2 2h.44a2 2 0 0 0 2-2v-.18a2 2 0 0 1 1-1.73l.43-.25a2 2 0 0 1 2 0l.15.08a2 2 0 0 0 2.73-.73l.22-.39a2 2 0 0 0-.73-2.73l-.15-.08a2 2 0 0 1-1-1.74v-.5a2 2 0 0 1 1-1.74l.15-.09a2 2 0 0 0 .73-2.73l-.22-.38a2 2 0 0 0-2.73-.73l-.15.08a2 2 0 0 1-2 0l-.43-.25a2 2 0 0 1-1-1.73V4a2 2 0 0 0-2-2z",
            circle(12f, 12f, 3f),
        )
    }
    val Back by lazy { icon("M19 12H5M12 19l-7-7 7-7") }
    val Video by lazy { icon(rrect(2f, 6f, 14f, 12f, 2f), "M16 10l6-3v10l-6-3") }
    val Lock by lazy { icon(rrect(5f, 11f, 14f, 10f, 2f), "M8 11V7a4 4 0 0 1 8 0v4") }
    val FileUpload by lazy { icon("M14 3H7a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V8zM14 3v5h5M12 18v-6M9 15l3-3 3 3") }
    val Eye by lazy { icon("M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12z", circle(12f, 12f, 3f)) }
    val EyeOff by lazy { icon("M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12z", circle(12f, 12f, 3f), "M3 3l18 18") }
    val Battery by lazy { icon(rrect(2f, 7f, 17f, 10f, 2f), "M22 11v2M6 10v4M10 10v4") }
    val Person by lazy { icon(circle(12f, 8f, 4f), "M4 21a8 8 0 0 1 16 0") }
    val Key by lazy { icon(circle(8f, 15f, 4f), "M11 12l9-9M17 6l3 3") }
    val Logout by lazy { icon("M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4M16 17l5-5-5-5M21 12H9") }
    val Play by lazy { icon("M7 4.5v15l12-7.5z", width = 2.2f) }
    val Close by lazy { icon("M6 6l12 12M18 6 6 18", width = 2.2f) }
    val ChevronRight by lazy { icon("M9 6l6 6-6 6") }
    val Share by lazy { icon(circle(18f, 5f, 3f), circle(6f, 12f, 3f), circle(18f, 19f, 3f), "M8.6 13.5l6.8 4M15.4 6.5l-6.8 4") }
    val Retry by lazy { icon("M21 12a9 9 0 1 1-2.64-6.36M21 3v6h-6") }

    private fun icon(vararg paths: String, width: Float = 2f): ImageVector =
        ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .apply {
                paths.forEach {
                    addPath(
                        pathData = addPathNodes(it),
                        fill = null,
                        stroke = SolidColor(Color.Black),
                        strokeLineWidth = width,
                        strokeLineCap = StrokeCap.Round,
                        strokeLineJoin = StrokeJoin.Round,
                    )
                }
            }
            .build()

    private fun circle(cx: Float, cy: Float, r: Float) =
        "M${cx - r} ${cy}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0"

    private fun rrect(x: Float, y: Float, w: Float, h: Float, r: Float): String {
        val iw = w - 2 * r
        val ih = h - 2 * r
        return "M${x + r} ${y}h${iw}a$r $r 0 0 1 $r ${r}v${ih}a$r $r 0 0 1 ${-r} ${r}" +
            "h${-iw}a$r $r 0 0 1 ${-r} ${-r}v${-ih}a$r $r 0 0 1 $r ${-r}z"
    }
}
