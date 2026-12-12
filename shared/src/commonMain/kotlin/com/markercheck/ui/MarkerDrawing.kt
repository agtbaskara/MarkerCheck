package com.markercheck.ui

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import com.markercheck.detection.MarkerStatus
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/** Outline colours; also shown in Help's legend. */
object OverlayColors {
    val confirmed = Color(0xFF2ECC71)
    val pending = Color(0xFFF1C40F)
    val ambiguous = Color(0xFFFF9F1A)
}

fun MarkerStatus.color(): Color = when (this) {
    MarkerStatus.Confirmed -> OverlayColors.confirmed
    MarkerStatus.Pending -> OverlayColors.pending
    MarkerStatus.Ambiguous -> OverlayColors.ambiguous
}

/** Orientation overlay: the marker's X and Y axes. */
object AxisColors {
    val x = Color(0xFFFF5A52)
    val y = Color(0xFF4AA8FF)
}

/** Overlay sizes in dp. */
object OverlayDp {
    const val EDGE = 4f
    const val LABEL_WIDTH = 170f
    const val LABEL_MARGIN = 4f
    const val AXIS_TAG = 20f
    const val BADGE = 24f
}

class MarkerAxes(
    /** 6 lines [x0, y0, x1, y1]: X shaft + 2 head strokes, then the same for Y. */
    val segments: List<FloatArray>,
    /** Centres [x, y] of the "X" and "Y" tags, just beyond the arrow tips. */
    val tags: List<FloatArray>,
)

/**
 * Orientation of a marker from its quad [x0, y0, … x3, y3] (corners clockwise
 * from the marker's top-left as printed), in the marker's own plane:
 * - X: from the centre to the middle of the right edge,
 * - Y: from the centre to the middle of the bottom edge (image convention:
 *   x right, y down, as in OpenCV's corner order).
 * [tagSize] and [minHead] are in the quad's units (view pixels on screen).
 */
fun markerAxes(q: FloatArray, tagSize: Float = OverlayDp.AXIS_TAG, minHead: Float = 8f): MarkerAxes {
    val cx = (q[0] + q[2] + q[4] + q[6]) / 4
    val cy = (q[1] + q[3] + q[5] + q[7]) / 4
    fun arrow(tx: Float, ty: Float): List<FloatArray> {
        val angle = atan2(ty - cy, tx - cx)
        val head = max(minHead, 0.3f * hypot(tx - cx, ty - cy))
        val spread = (35 * PI / 180).toFloat()
        return listOf(
            floatArrayOf(cx, cy, tx, ty),
            floatArrayOf(tx, ty, tx - head * cos(angle + spread), ty - head * sin(angle + spread)),
            floatArrayOf(tx, ty, tx - head * cos(angle - spread), ty - head * sin(angle - spread)),
        )
    }
    // A point pushed `d` further out from the centre (tags sit past the tips).
    fun beyond(px: Float, py: Float, d: Float): FloatArray {
        val l = hypot(px - cx, py - cy).takeIf { it > 0f } ?: 1f
        return floatArrayOf(px + (px - cx) / l * d, py + (py - cy) / l * d)
    }
    val rx = (q[2] + q[4]) / 2
    val ry = (q[3] + q[5]) / 2
    val bx = (q[4] + q[6]) / 2
    val by = (q[5] + q[7]) / 2
    return MarkerAxes(
        segments = arrow(rx, ry) + arrow(bx, by),
        tags = listOf(beyond(rx, ry, tagSize * 0.8f), beyond(bx, by, tagSize * 0.8f)),
    )
}

/** Draws the 4 outline edges of a quad. */
fun DrawScope.drawQuad(q: FloatArray, color: Color) {
    val width = OverlayDp.EDGE.dp2px(this)
    for (k in 0 until 4) {
        val n = (k + 1) % 4
        drawLine(color, Offset(q[2 * k], q[2 * k + 1]), Offset(q[2 * n], q[2 * n + 1]), width, StrokeCap.Round)
    }
}

/** X/Y arrows only (tags are drawn separately, on top of labels). */
fun DrawScope.drawAxisArrows(axes: MarkerAxes) {
    val width = OverlayDp.EDGE.dp2px(this)
    axes.segments.forEachIndexed { k, s ->
        drawLine(
            if (k < 3) AxisColors.x else AxisColors.y,
            Offset(s[0], s[1]), Offset(s[2], s[3]), width, StrokeCap.Round,
        )
    }
}

private val tagStyle = TextStyle(color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)

/** Round "X" / "Y" tags at the arrow tips. */
fun DrawScope.drawAxisTags(axes: MarkerAxes, measurer: TextMeasurer) {
    val r = OverlayDp.AXIS_TAG.dp2px(this) / 2
    listOf("X" to AxisColors.x, "Y" to AxisColors.y).forEachIndexed { k, (text, color) ->
        val c = Offset(axes.tags[k][0], axes.tags[k][1])
        drawCircle(Color(0xB3000000), r, c)
        drawCircle(color, r - 1.dp2px(this), c, style = Stroke(2.dp2px(this)))
        val layout = measurer.measure(text, tagStyle)
        drawText(layout, topLeft = c - Offset(layout.size.width / 2f, layout.size.height / 2f))
    }
}

private val labelStyle = TextStyle(
    color = Color.White,
    fontSize = 13.sp,
    lineHeight = 17.sp,
    fontWeight = FontWeight.Bold,
    textAlign = TextAlign.Center,
)

/** Measures a marker label (fixed width, centred text). */
fun DrawScope.measureLabel(measurer: TextMeasurer, caption: String): TextLayoutResult {
    val inner = (OverlayDp.LABEL_WIDTH - 2 * 8f).dp2px(this).toInt()
    return measurer.measure(caption, labelStyle, constraints = Constraints.fixedWidth(inner), maxLines = 4)
}

/** Draws a label box (dark, coloured border) with its top-left at [topLeft]. */
fun DrawScope.drawLabel(layout: TextLayoutResult, topLeft: Offset, borderColor: Color) {
    val size = labelSize(layout)
    val radius = CornerRadius(6.dp2px(this))
    drawRoundRect(Color(0xA6000000), topLeft, size, radius)
    val border = 2.dp2px(this)
    drawRoundRect(
        borderColor, topLeft + Offset(border / 2, border / 2),
        Size(size.width - border, size.height - border), radius, style = Stroke(border),
    )
    drawText(layout, topLeft = topLeft + Offset(8.dp2px(this), 4.dp2px(this)))
}

fun DrawScope.labelSize(layout: TextLayoutResult): Size =
    Size(OverlayDp.LABEL_WIDTH.dp2px(this), layout.size.height + 8.dp2px(this))

private val badgeStyle = TextStyle(color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)

/** Numbered badge (photo results), centred on [center]. */
fun DrawScope.drawBadge(number: Int, center: Offset, color: Color, measurer: TextMeasurer) {
    drawCircle(color, OverlayDp.BADGE.dp2px(this) / 2, center)
    val layout = measurer.measure(number.toString(), badgeStyle)
    drawText(layout, topLeft = center - Offset(layout.size.width / 2f, layout.size.height / 2f))
}

fun Float.dp2px(scope: DrawScope): Float = this * scope.density

fun Int.dp2px(scope: DrawScope): Float = this * scope.density
