package com.markercheck.detection

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * While locked, the main detector searches only the locked families and IDs,
 * so it cannot see that a marker is also a valid code of another family. The
 * background probe (all families, exact codes) can: its ambiguous readings are
 * folded into the frame's result here, so the scan screen warns about them
 * instead of showing nothing (or a single, possibly wrong, reading).
 */

/** All candidates of a reading, sorted: the same physical marker gives the same key. */
fun ambiguityKey(m: MarkerDetection): String =
    (listOf(m.reading) + m.alternatives).map { markerKey(it) }.sorted().joinToString("|")

/** True if the two quads (corners [x0, y0, … x3, y3]) are the same printed marker. */
fun sameMarker(a: FloatArray, b: FloatArray): Boolean {
    val side = minOf(sqrt(quadArea(a)), sqrt(quadArea(b)))
    if (side <= 0f) return false
    val dx = centerX(a) - centerX(b)
    val dy = centerY(a) - centerY(b)
    return sqrt(dx * dx + dy * dy) < 0.25f * side
}

/**
 * [result] with the probe's ambiguous [warnings] (same frame size) added: a
 * main reading of the same marker becomes ambiguous (it takes the warning's
 * other candidates and is no longer confirmed, so it does not lock a family
 * and goes to History with every candidate); warnings no main reading matches
 * are added as they are.
 */
fun withAmbiguityWarnings(result: DetectionResult, warnings: List<MarkerDetection>): DetectionResult {
    if (warnings.isEmpty()) return result
    val used = HashSet<MarkerDetection>()
    val markers = result.markers.map { m ->
        val w = warnings.firstOrNull { it !in used && sameMarker(it.corners, m.corners) } ?: return@map m
        used += w
        val others = (listOf(w.reading) + w.alternatives + m.alternatives).filter { it != m.reading }.distinct()
        MarkerDetection(m.family, m.id, m.corners, others, m.streak, confirmed = false, steady = m.steady)
    } + warnings.filter { it !in used }
    return DetectionResult(result.frameWidth, result.frameHeight, result.strict, markers)
}

private fun quadArea(q: FloatArray): Float {
    var s = 0f
    for (k in 0 until 4) {
        val n = (k + 1) % 4
        s += q[2 * k] * q[2 * n + 1] - q[2 * n] * q[2 * k + 1]
    }
    return abs(s) / 2
}

private fun centerX(q: FloatArray) = (q[0] + q[2] + q[4] + q[6]) / 4

private fun centerY(q: FloatArray) = (q[1] + q[3] + q[5] + q[7]) / 4
