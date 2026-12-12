package com.markercheck.detection

/**
 * Marker families the detector can read: OpenCV's ArUco module, then the
 * AprilTag 3 families (official AprilTag library).
 *
 * ArUco size variants (4X4_50 / _100 / _250 / _1000) share codes for the same
 * ID and cannot be told apart, so each grid size is a single family.
 *
 * The order must match `markercheck::kAllFamilies` in cpp/MarkerDetector.hpp:
 * the native bridge passes families by index.
 */
enum class MarkerFamily(
    /** Stable machine name, as in the C++ core and the logs ("aruco4x4"). */
    val key: String,
) {
    Aruco4x4("aruco4x4"),
    Aruco5x5("aruco5x5"),
    Aruco6x6("aruco6x6"),
    Aruco7x7("aruco7x7"),
    ArucoOriginal("arucoOriginal"),
    ArucoMip36h12("arucoMip36h12"),
    AprilTag16h5("apriltag16h5"),
    AprilTag25h9("apriltag25h9"),
    AprilTag36h10("apriltag36h10"),
    AprilTag36h11("apriltag36h11"),
    TagStandard41h12("tagStandard41h12"),
    TagStandard52h13("tagStandard52h13"),
    TagCircle21h7("tagCircle21h7"),
    TagCircle49h12("tagCircle49h12"),
    TagCustom48h12("tagCustom48h12");

    companion object {
        fun fromKey(key: String): MarkerFamily? = entries.firstOrNull { it.key == key }
    }
}

/** One family + ID reading. */
data class MarkerReading(val family: MarkerFamily, val id: Int)

class MarkerDetection(
    val family: MarkerFamily,
    val id: Int,
    /** 4 corners [x0, y0, … x3, y3] in image pixels, clockwise from the marker's top-left. */
    val corners: FloatArray,
    /** Other readings of the same physical marker. Non-empty = ambiguous. */
    val alternatives: List<MarkerReading> = emptyList(),
    /** Consecutive processed frames this reading has been seen. */
    val streak: Int = 1,
    /** Steady and not ambiguous. */
    val confirmed: Boolean = false,
    /** Seen for confirmFrames frames and at least confirmMs (ambiguous ones too). */
    val steady: Boolean = confirmed,
) {
    val reading: MarkerReading get() = MarkerReading(family, id)
    val ambiguous: Boolean get() = alternatives.isNotEmpty()
}

class DetectionResult(
    /** Size of the image the corners refer to. */
    val frameWidth: Int,
    val frameHeight: Int,
    /** Whether this frame was processed in strict (Identify) mode. */
    val strict: Boolean,
    val markers: List<MarkerDetection>,
)

data class DetectorOptions(
    /** Families to search; empty = all. */
    val families: List<MarkerFamily>,
    /** true = Identify mode (exact codewords only), false = Scan mode (error correction). */
    val strict: Boolean,
    /** Frames are downscaled so their longer side is at most this (0 = never). */
    val maxSide: Int,
    /** ArUco NxN grids: search IDs 0..arucoIdCount-1 (50, 100, 250 or 1000). */
    val arucoIdCount: Int,
    /** Consecutive frames a reading needs before it is confirmed. */
    val confirmFrames: Int,
    /** ...spanning at least this many ms (frame rates differ between phones). */
    val confirmMs: Int = CONFIRM_MS,
)

/** Identifies one reading across frames: "aruco4x4#7". */
fun markerKey(family: MarkerFamily, id: Int): String = "${family.key}#$id"

fun markerKey(r: MarkerReading): String = markerKey(r.family, r.id)

/**
 * One-line summary for logs and change detection, e.g. "aruco4x4#7 apriltag36h11#3".
 * Ambiguous readings list all candidates: "aruco5x5#42|apriltag25h9#8?".
 */
fun summarize(result: DetectionResult): String =
    result.markers.joinToString(" ") { summarizeMarker(it) }

private fun summarizeMarker(m: MarkerDetection): String {
    val main = markerKey(m.family, m.id)
    if (m.alternatives.isEmpty()) return main
    return "$main|${m.alternatives.joinToString("|") { markerKey(it) }}?"
}

/**
 * What the UI shows for a result: which markers, and each one's status
 * (confirmed / progress / ambiguity). Positions are left out on purpose.
 */
fun uiSignature(result: DetectionResult, confirmFrames: Int): String =
    result.markers.joinToString(" ") { m ->
        "${summarizeMarker(m)}:${if (m.confirmed) 1 else 0}:${minOf(m.streak, confirmFrames)}"
    }

/**
 * [result] with its markers in reading order (rows top to bottom, each row
 * left to right), so the numbers on a photo follow the picture. Markers whose
 * centres are less than half a marker apart vertically share a row.
 */
fun inReadingOrder(result: DetectionResult): DetectionResult {
    if (result.markers.size < 2) return result
    fun cx(m: MarkerDetection) = (m.corners[0] + m.corners[2] + m.corners[4] + m.corners[6]) / 4
    fun cy(m: MarkerDetection) = (m.corners[1] + m.corners[3] + m.corners[5] + m.corners[7]) / 4
    fun side(m: MarkerDetection): Float {
        var s = 0f
        for (k in 0 until 4) {
            val n = (k + 1) % 4
            s += m.corners[2 * k] * m.corners[2 * n + 1] - m.corners[2 * n] * m.corners[2 * k + 1]
        }
        return kotlin.math.sqrt(kotlin.math.abs(s) / 2)
    }
    val rows = ArrayList<MutableList<MarkerDetection>>()
    for (m in result.markers.sortedBy { cy(it) }) {
        val row = rows.lastOrNull()
        if (row != null && cy(m) - cy(row[0]) < side(row[0]) / 2) row += m else rows += mutableListOf(m)
    }
    val ordered = rows.flatMap { row -> row.sortedBy { cx(it) } }
    return DetectionResult(result.frameWidth, result.frameHeight, result.strict, ordered)
}
