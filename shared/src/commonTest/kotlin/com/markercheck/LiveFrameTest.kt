package com.markercheck

import com.markercheck.detection.LiveFrame
import com.markercheck.detection.LiveMarker
import com.markercheck.detection.MarkerStatus
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LiveFrameTest {
    private fun frame(dx: Float = 0f, caption: String = "ArUco 4×4 · ID 7") = LiveFrame(
        listOf(LiveMarker(floatArrayOf(0f + dx, 0f, 10f, 0f, 10f, 10f, 0f, 10f), caption, MarkerStatus.Confirmed)),
    )

    @Test fun sameWithinTolerance() = assertTrue(frame().looksLike(frame(dx = 0.3f)))
    @Test fun movedMarker() = assertFalse(frame().looksLike(frame(dx = 2f)))
    @Test fun captionChange() = assertFalse(frame().looksLike(frame(caption = "ArUco 4×4 · ID 7 (1/2)")))
    @Test fun markerCountChange() = assertFalse(frame().looksLike(LiveFrame.Empty))
}
