package com.markercheck

import com.markercheck.detection.DetectionResult
import com.markercheck.detection.MarkerDetection
import com.markercheck.detection.MarkerFamily
import com.markercheck.detection.MarkerReading
import com.markercheck.detection.ambiguityKey
import com.markercheck.detection.sameMarker
import com.markercheck.detection.withAmbiguityWarnings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class AmbiguityTest {
    private fun square(x: Float, y: Float, side: Float = 100f) =
        floatArrayOf(x, y, x + side, y, x + side, y + side, x, y + side)

    private val aruco = MarkerReading(MarkerFamily.Aruco4x4, 227)
    private val april = MarkerReading(MarkerFamily.AprilTag16h5, 16)

    private fun warning(at: FloatArray) =
        MarkerDetection(MarkerFamily.AprilTag16h5, 16, at, listOf(aruco), streak = 5)

    @Test fun keyIsTheSameWhicheverCandidateLeads() {
        val a = MarkerDetection(aruco.family, aruco.id, square(0f, 0f), listOf(april))
        assertEquals(ambiguityKey(a), ambiguityKey(warning(square(0f, 0f))))
    }

    @Test fun sameMarkerMeansNearbyCentres() {
        assertTrue(sameMarker(square(0f, 0f), square(10f, 5f, 110f)))
        assertFalse(sameMarker(square(0f, 0f), square(200f, 0f)))
    }

    @Test fun lockedReadingOfTheSameMarkerBecomesAmbiguous() {
        val main = MarkerDetection(aruco.family, aruco.id, square(0f, 0f), streak = 9, confirmed = true)
        val other = MarkerDetection(MarkerFamily.Aruco4x4, 7, square(400f, 0f), streak = 9, confirmed = true)
        val out = withAmbiguityWarnings(DetectionResult(640, 480, false, listOf(main, other)), listOf(warning(square(4f, 2f))))
        assertEquals(2, out.markers.size)
        val m = out.markers[0]
        assertEquals(aruco, m.reading)
        assertEquals(listOf(april), m.alternatives)
        assertFalse(m.confirmed)
        assertSame(other, out.markers[1])
    }

    @Test fun warningTheLockedSearchMissedIsAdded() {
        val w = warning(square(0f, 0f))
        val out = withAmbiguityWarnings(DetectionResult(640, 480, false, emptyList()), listOf(w))
        assertEquals(listOf(w), out.markers)
    }

    @Test fun noWarningsKeepsTheResult() {
        val r = DetectionResult(640, 480, false, emptyList())
        assertSame(r, withAmbiguityWarnings(r, emptyList()))
    }
}

class ReadingOrderTest {
    private fun at(x: Float, y: Float, id: Int) = com.markercheck.detection.MarkerDetection(
        MarkerFamily.Aruco4x4, id, floatArrayOf(x, y, x + 100, y, x + 100, y + 100, x, y + 100),
    )

    @Test fun rowsTopToBottomThenLeftToRight() {
        // Row 1 at y≈0 (one slightly lower), row 2 at y≈300, given out of order.
        val markers = listOf(at(400f, 310f, 6), at(0f, 0f, 1), at(500f, 20f, 3), at(0f, 300f, 4), at(250f, -10f, 2), at(200f, 290f, 5))
        val out = com.markercheck.detection.inReadingOrder(DetectionResult(800, 600, true, markers))
        assertEquals(listOf(1, 2, 3, 4, 5, 6), out.markers.map { it.id })
    }
}

class FamilyOrderTest {
    // Families cross the JNI bridge by index: this order must match
    // markercheck::kAllFamilies and familyName() in cpp/MarkerDetector.*.
    @Test fun matchesTheNativeOrder() {
        assertEquals(
            listOf(
                "aruco4x4", "aruco5x5", "aruco6x6", "aruco7x7", "arucoOriginal", "arucoMip36h12",
                "apriltag16h5", "apriltag25h9", "apriltag36h10", "apriltag36h11",
                "tagStandard41h12", "tagStandard52h13", "tagCircle21h7", "tagCircle49h12", "tagCustom48h12",
            ),
            MarkerFamily.entries.map { it.key },
        )
        // Every family has picker info.
        assertEquals(MarkerFamily.entries.toSet(), com.markercheck.detection.FAMILIES.map { it.family }.toSet())
    }
}
