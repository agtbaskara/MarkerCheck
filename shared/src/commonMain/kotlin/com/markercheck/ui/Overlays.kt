package com.markercheck.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.rememberTextMeasurer
import com.markercheck.detection.DetectionResult
import com.markercheck.detection.LiveFrame
import com.markercheck.detection.status

/**
 * Live camera overlay: outlines, labels and (optionally) X/Y arrows of the
 * newest frame. Reads [frame] only while drawing, so a new camera frame
 * redraws the canvas without recomposing anything.
 */
@Composable
fun LiveMarkerOverlay(
    frame: State<LiveFrame>,
    showAxes: Boolean,
    /** Labels are not placed above this y (px), e.g. below the top bar. */
    minLabelTop: Float,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    Canvas(modifier) {
        val markers = frame.value.markers
        val tagged = ArrayList<MarkerAxes>()
        for (m in markers) {
            val q = m.viewQuad
            val color = m.status.color()
            drawQuad(q, color)
            val axes = if (showAxes) markerAxes(q, OverlayDp.AXIS_TAG.dp2px(this), 8.dp2px(this)) else null
            axes?.let { drawAxisArrows(it); tagged += it }

            // Label above the marker if there is room, otherwise below it. With
            // axes shown, leave room for an "X"/"Y" tag between marker and label.
            var top = Float.MAX_VALUE
            var bottom = -Float.MAX_VALUE
            var cx = 0f
            for (k in 0 until 4) {
                top = minOf(top, q[2 * k + 1])
                bottom = maxOf(bottom, q[2 * k + 1])
                cx += q[2 * k] / 4
            }
            val layout = measureLabel(measurer, m.caption)
            val box = labelSize(layout)
            val gap = (if (showAxes) OverlayDp.AXIS_TAG + 6 else 4f).dp2px(this)
            val above = top - box.height - gap
            val margin = OverlayDp.LABEL_MARGIN.dp2px(this)
            val left = (cx - box.width / 2).coerceIn(margin, maxOf(margin, size.width - box.width - margin))
            drawLabel(layout, Offset(left, if (above >= minLabelTop) above else bottom + gap), color)
        }
        // Tags after the labels, so they stay visible where the two overlap.
        tagged.forEach { drawAxisTags(it, measurer) }
    }
}

/**
 * Markers found in a still image, drawn over it: outlines with a 1-based
 * number badge matching the list below the photo (labels would crowd dense
 * photos). [toView] maps image pixels to this canvas.
 */
@Composable
fun PhotoMarkerOverlay(
    result: DetectionResult,
    showAxes: Boolean,
    toView: (FloatArray) -> FloatArray,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    Canvas(modifier) {
        result.markers.forEachIndexed { i, m ->
            val q = toView(m.corners)
            val color = m.status().color()
            drawQuad(q, color)
            val axes = if (showAxes) markerAxes(q, OverlayDp.AXIS_TAG.dp2px(this), 8.dp2px(this)) else null
            axes?.let {
                drawAxisArrows(it)
                drawAxisTags(it, measurer)
            }
            val minX = minOf(minOf(q[0], q[2]), minOf(q[4], q[6]))
            val minY = minOf(minOf(q[1], q[3]), minOf(q[5], q[7]))
            drawBadge(i + 1, Offset(minX, minY), color, measurer)
        }
    }
}
