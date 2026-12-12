package com.markercheck

import com.markercheck.detection.ArucoRange
import com.markercheck.detection.DetectionResult
import com.markercheck.detection.LockHow
import com.markercheck.detection.MarkerDetection
import com.markercheck.detection.MarkerFamily
import com.markercheck.detection.MarkerFamily.AprilTag16h5
import com.markercheck.detection.MarkerFamily.AprilTag25h9
import com.markercheck.detection.MarkerFamily.AprilTag36h11
import com.markercheck.detection.MarkerFamily.Aruco4x4
import com.markercheck.detection.MarkerFamily.Aruco5x5
import com.markercheck.detection.MarkerFamily.Aruco6x6
import com.markercheck.detection.MarkerFamily.ArucoOriginal
import com.markercheck.detection.MarkerReading
import com.markercheck.detection.MarkerStatus
import com.markercheck.detection.ScanMode
import com.markercheck.detection.detectorOptions
import com.markercheck.detection.effectiveIdCount
import com.markercheck.detection.familiesShareGrid
import com.markercheck.detection.familiesShortLabel
import com.markercheck.detection.familiesToLock
import com.markercheck.detection.idCountFor
import com.markercheck.detection.markerCaption
import com.markercheck.detection.neededIdCount
import com.markercheck.detection.nextLock
import com.markercheck.detection.probeOptions
import com.markercheck.detection.status
import com.markercheck.detection.summarize
import com.markercheck.detection.uiSignature
import com.markercheck.ui.markerAxes
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun marker(
    family: MarkerFamily = Aruco4x4,
    id: Int = 7,
    streak: Int = 5,
    confirmed: Boolean = true,
    alternatives: List<MarkerReading> = emptyList(),
    corners: FloatArray = FloatArray(8),
) = MarkerDetection(family, id, corners, alternatives, streak, confirmed)

private fun result(vararg markers: MarkerDetection, strict: Boolean = true) =
    DetectionResult(1280, 720, strict, markers.toList())

class FamiliesToLockTest {
    @Test fun locksToTheFamilyOfAConfirmedReading() {
        assertEquals(listOf(Aruco4x4), familiesToLock(result(marker())))
    }

    @Test fun waitsWhileReadingsAreStillConfirming() {
        assertNull(familiesToLock(result(marker(confirmed = false, streak = 2))))
    }

    @Test fun locksToEveryFamilyInView() {
        assertEquals(
            listOf(Aruco4x4, AprilTag36h11),
            familiesToLock(result(marker(AprilTag36h11, 3), marker(), marker(id = 9))),
        )
    }

    @Test fun waitsForASecondFamilyStillConfirming() {
        assertNull(familiesToLock(result(marker(), marker(AprilTag36h11, confirmed = false, streak = 3))))
    }

    @Test fun neverLocksFromAmbiguousReadingsButTheyDoNotBlock() {
        val ambiguous = marker(confirmed = false, alternatives = listOf(MarkerReading(AprilTag16h5, 3)))
        assertNull(familiesToLock(result(ambiguous)))
        assertEquals(listOf(Aruco4x4), familiesToLock(result(ambiguous, marker())))
    }

    @Test fun ignoresScanModeResults() {
        assertNull(familiesToLock(result(marker(), strict = false)))
        // Strict but from a locked mode (2-frame confirmation).
        assertNull(familiesToLock(result(marker(streak = 2))))
    }

    @Test fun handlesNoResult() {
        assertNull(familiesToLock(null))
    }
}

class NextLockTest {
    private val auto = ScanMode.Locked(listOf(Aruco4x4), LockHow.Auto, 50)
    private val tag = marker(AprilTag36h11, 3)

    @Test fun locksFromIdentifyWithTheIdRangeTheMarkersNeed() {
        assertEquals(auto, nextLock(ScanMode.Identify, result(marker()), null))
        assertEquals(auto.copy(idCount = 250), nextLock(ScanMode.Identify, result(marker(id = 120)), null))
    }

    @Test fun addsANewFamilyTheProbeConfirmsWhileAutoLocked() {
        assertEquals(
            auto.copy(families = listOf(Aruco4x4, AprilTag36h11)),
            nextLock(auto, null, result(tag, marker())),
        )
    }

    @Test fun keepsTheLockWhenTheProbeFindsNothingNew() {
        assertNull(nextLock(auto, null, result(marker())))
    }

    @Test fun widensTheIdRangeNeverNarrowsIt() {
        assertEquals(auto.copy(idCount = 1000), nextLock(auto, null, result(marker(id = 612))))
        assertNull(nextLock(auto.copy(idCount = 250), null, result(marker())))
    }

    @Test fun ignoresUnconfirmedOrAmbiguousReadingsForTheRange() {
        val pending = marker(id = 612, confirmed = false, streak = 2)
        val ambiguous = marker(id = 612, confirmed = false, alternatives = listOf(MarkerReading(AprilTag16h5, 3)))
        assertNull(nextLock(auto, null, result(pending)))
        assertNull(nextLock(auto, null, result(ambiguous)))
    }

    @Test fun manualNeverAddsFamiliesButStillWidensTheRange() {
        val manual = auto.copy(how = LockHow.Manual)
        assertNull(nextLock(manual, null, result(tag)))
        assertEquals(manual.copy(idCount = 100), nextLock(manual, null, result(marker(id = 70))))
    }
}

class IdRangeTest {
    @Test fun picksTheSmallestStandardRangeHoldingAnId() {
        assertEquals(listOf(50, 50, 100, 100, 250, 1000, 1000), listOf(0, 49, 50, 99, 249, 250, 999).map(::idCountFor))
    }

    @Test fun usesTheLargestRangeWhileIdentifyingTheLearnedOneWhenLocked() {
        val locked = ScanMode.Locked(listOf(Aruco4x4), LockHow.Auto, 100)
        assertEquals(1000, effectiveIdCount(ScanMode.Identify, ArucoRange.Auto))
        assertEquals(100, effectiveIdCount(locked, ArucoRange.Auto))
        assertEquals(250, effectiveIdCount(locked, ArucoRange.Fixed(250)))
    }

    @Test fun onlyCountsArucoNxNFamilies() {
        assertNull(neededIdCount(result(marker(ArucoOriginal, 900))))
    }
}

class OptionsTest {
    @Test fun identifySearchesEverythingStrictly() {
        val o = detectorOptions(ScanMode.Identify, ArucoRange.Auto)
        assertTrue(o.families.isEmpty())
        assertTrue(o.strict)
        assertEquals(5, o.confirmFrames)
        assertEquals(1000, o.arucoIdCount)
    }

    @Test fun lockedKeepsExactMatchingOnlyForSharedGrids() {
        val locked = ScanMode.Locked(listOf(Aruco4x4), LockHow.Auto, 50)
        assertFalse(detectorOptions(locked, ArucoRange.Auto).strict)
        assertTrue(detectorOptions(locked.copy(families = listOf(Aruco6x6, AprilTag36h11)), ArucoRange.Auto).strict)
        assertEquals(2, detectorOptions(locked, ArucoRange.Auto).confirmFrames)
    }

    @Test fun probeRunsWhenItCanChangeTheLock() {
        val auto = ScanMode.Locked(listOf(Aruco4x4), LockHow.Auto, 50)
        val manual = auto.copy(how = LockHow.Manual)
        assertNull(probeOptions(ScanMode.Identify, ArucoRange.Auto))
        assertEquals(emptyList(), probeOptions(auto, ArucoRange.Auto)?.families)
        assertEquals(listOf(Aruco4x4), probeOptions(manual, ArucoRange.Auto)?.families)
        assertNull(probeOptions(manual, ArucoRange.Fixed(50)))
        assertNull(probeOptions(manual.copy(families = listOf(AprilTag36h11)), ArucoRange.Auto))
    }
}

class MarkerAxesTest {
    @Test fun xPointsToTheRightEdgeYToTheBottomEdge() {
        // Upright square: top-left corner first.
        val axes = markerAxes(floatArrayOf(0f, 0f, 100f, 0f, 100f, 100f, 0f, 100f))
        assertEquals(6, axes.segments.size)
        assertContentEquals(floatArrayOf(50f, 50f, 100f, 50f), axes.segments[0])
        assertContentEquals(floatArrayOf(50f, 50f, 50f, 100f), axes.segments[3])
        // Head strokes start at the tip and go back, one to each side.
        for (h in axes.segments.subList(1, 3)) {
            assertEquals(100f, h[0])
            assertEquals(50f, h[1])
            assertTrue(h[2] < 100f)
        }
        // Tags: just beyond each arrow tip.
        assertEquals(2, axes.tags.size)
        assertTrue(axes.tags[0][0] > 100f)
        assertTrue(axes.tags[1][1] > 100f)
    }

    @Test fun followsATurnedMarker() {
        // Turned 90° clockwise: its top-left corner is now top-right, X points down.
        val axes = markerAxes(floatArrayOf(100f, 0f, 100f, 100f, 0f, 100f, 0f, 0f))
        assertContentEquals(floatArrayOf(50f, 50f, 50f, 100f), axes.segments[0])
        assertContentEquals(floatArrayOf(50f, 50f, 0f, 50f), axes.segments[3])
    }
}

class LabelsTest {
    @Test fun keepsThePillToOneShortLine() {
        assertEquals("ArUco 4×4", familiesShortLabel(listOf(Aruco4x4)))
        assertEquals("ArUco 4×4 + 5×5", familiesShortLabel(listOf(Aruco4x4, Aruco5x5)))
        assertEquals("ArUco 6×6 + AprilTag 36h11", familiesShortLabel(listOf(Aruco6x6, AprilTag36h11)))
        assertEquals("3 families", familiesShortLabel(listOf(Aruco4x4, Aruco5x5, AprilTag16h5)))
    }

    @Test fun flagsFamiliesThatCanCollide() {
        assertTrue(familiesShareGrid(listOf(Aruco6x6, AprilTag36h11)))
        assertFalse(familiesShareGrid(listOf(Aruco4x4, AprilTag36h11)))
    }

    @Test fun captionsAndColours() {
        assertEquals("ArUco 4×4 · ID 7", markerCaption(marker(), 5))
        assertEquals(MarkerStatus.Confirmed, marker().status())
        val pending = marker(confirmed = false, streak = 3)
        assertEquals("ArUco 4×4 · ID 7 …", markerCaption(pending, 5))
        assertEquals(MarkerStatus.Pending, pending.status())
        val ambiguous = marker(Aruco5x5, 42, confirmed = false, alternatives = listOf(MarkerReading(AprilTag25h9, 8)))
        assertEquals("Ambiguous:\nArUco 5×5 · ID 42\nAprilTag 25h9 · ID 8", markerCaption(ambiguous, 5))
        assertEquals(MarkerStatus.Ambiguous, ambiguous.status())
    }

    @Test fun summarizeJoinsReadingsAndMarksAmbiguousOnes() {
        val r = result(marker(), marker(Aruco5x5, 42, alternatives = listOf(MarkerReading(AprilTag25h9, 8))))
        assertEquals("aruco4x4#7 aruco5x5#42|apriltag25h9#8?", summarize(r))
    }

    @Test fun uiSignatureIgnoresMovementAndStreaksPastConfirmation() {
        val a = result(marker(streak = 9, corners = FloatArray(8) { 1f }))
        val b = result(marker(streak = 30, corners = FloatArray(8) { 5f }))
        assertEquals(uiSignature(a, 5), uiSignature(b, 5))
        assertNotEquals(
            uiSignature(result(marker(streak = 2, confirmed = false)), 5),
            uiSignature(result(marker(streak = 3, confirmed = false)), 5),
        )
    }
}
