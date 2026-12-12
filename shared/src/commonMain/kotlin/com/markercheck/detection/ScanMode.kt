package com.markercheck.detection

/** The ArUco ID range setting: follow the IDs seen, or a fixed size. */
sealed interface ArucoRange {
    data object Auto : ArucoRange
    data class Fixed(val count: Int) : ArucoRange
}

enum class LockHow { Auto, Manual }

/**
 * Identify: search all families with exact codewords until readings are confirmed.
 * Locked (Scan): search only the locked families (one or several, for sites
 * that mix marker types). [Locked.idCount] is the ArUco ID range learned from
 * the markers seen; it applies while the ID range setting is Auto.
 */
sealed interface ScanMode {
    data object Identify : ScanMode
    data class Locked(
        val families: List<MarkerFamily>,
        val how: LockHow,
        val idCount: Int,
    ) : ScanMode
}

/** Smallest ArUco ID range, where an auto range starts. */
val MIN_ID_COUNT: Int = ARUCO_ID_COUNTS.first()

/** Largest ArUco ID range: what Identify and the background pass search in auto. */
val MAX_ID_COUNT: Int = ARUCO_ID_COUNTS.last()

/** Frames a reading must persist before it counts (handover: start with N = 5). */
const val IDENTIFY_CONFIRM_FRAMES = 5

/** Once locked the family is known: fewer frames, the time below still applies. */
const val SCAN_CONFIRM_FRAMES = 2

/**
 * A reading must also stay in view this long before it counts (locks, goes to
 * History). False readings of textures and frames flicker for less than this
 * (phone, 2026-12-12: ArUco Original #1023 confirmed in ~0.25 s at 8 fps).
 */
const val CONFIRM_MS = 1000

/** Camera frames are downscaled to this longer side before detection. */
const val MAX_SIDE = 640

/** Families in a stable (picker) order, without duplicates. */
fun sortFamilies(families: Iterable<MarkerFamily>): List<MarkerFamily> {
    val set = families.toSet()
    return FAMILIES.map { it.family }.filter { it in set }
}

/**
 * True if two of the families use the same bit grid. Their codes can collide,
 * so Scan mode then keeps exact matching (no error correction) to avoid one
 * family's marker being "corrected" into another family's code.
 */
fun familiesShareGrid(families: List<MarkerFamily>): Boolean {
    val grids = families.map { it.info.grid }
    return grids.toSet().size < grids.size
}

/**
 * Families to auto-lock to, from a strict (Identify) result: every family with a
 * confirmed reading, but only once no unambiguous reading is still confirming,
 * so a second marker type in view is not left out by locking too early.
 * Ambiguous readings never pick a family (the user chooses those).
 */
fun familiesToLock(result: DetectionResult?): List<MarkerFamily>? {
    if (result == null || !result.strict) return null
    val clear = result.markers.filter { !it.ambiguous }
    // The streak check also rejects late results from a locked (2-frame) mode.
    if (clear.isEmpty() || !clear.all { it.confirmed && it.streak >= IDENTIFY_CONFIRM_FRAMES }) return null
    return sortFamilies(clear.map { it.family })
}

/** Smallest ArUco ID range that includes [id]. */
fun idCountFor(id: Int): Int = ARUCO_ID_COUNTS.firstOrNull { id < it } ?: MAX_ID_COUNT

/**
 * ArUco ID range needed for the confirmed, unambiguous ArUco NxN readings of a
 * strict result (optionally only of [families]); null if there are none.
 */
fun neededIdCount(result: DetectionResult?, families: List<MarkerFamily>? = null): Int? {
    if (result == null || !result.strict) return null
    var maxId = -1
    for (m in result.markers) {
        if (m.confirmed && !m.ambiguous && m.streak >= IDENTIFY_CONFIRM_FRAMES &&
            m.family.info.sizedAruco && (families == null || m.family in families)
        ) {
            maxId = maxOf(maxId, m.id)
        }
    }
    return if (maxId < 0) null else idCountFor(maxId)
}

/** ArUco IDs searched in [mode] with the given range setting. */
fun effectiveIdCount(mode: ScanMode, arucoRange: ArucoRange): Int = when (arucoRange) {
    is ArucoRange.Fixed -> arucoRange.count
    ArucoRange.Auto -> when (mode) {
        ScanMode.Identify -> MAX_ID_COUNT
        is ScanMode.Locked -> mode.idCount
    }
}

/** Detector settings for the live camera in [mode]. */
fun detectorOptions(mode: ScanMode, arucoRange: ArucoRange): DetectorOptions {
    val idCount = effectiveIdCount(mode, arucoRange)
    return when (mode) {
        ScanMode.Identify -> DetectorOptions(
            families = emptyList(),
            strict = true,
            maxSide = MAX_SIDE,
            arucoIdCount = idCount,
            confirmFrames = IDENTIFY_CONFIRM_FRAMES,
        )
        is ScanMode.Locked -> DetectorOptions(
            families = mode.families,
            strict = familiesShareGrid(mode.families),
            maxSide = MAX_SIDE,
            arucoIdCount = idCount,
            confirmFrames = SCAN_CONFIRM_FRAMES,
        )
    }
}

/**
 * The background Identify pass while locked, or null when not needed. It
 * searches with exact matching:
 * - auto-lock: every family, so a new marker type on site is added;
 * - auto ID range: up to the largest range, so higher IDs widen the range
 *   (in Manual, only the ticked families).
 * Identify mode already searches everything, so it needs no probe.
 */
fun probeOptions(mode: ScanMode, arucoRange: ArucoRange): DetectorOptions? {
    if (mode !is ScanMode.Locked) return null
    val families = when {
        mode.how == LockHow.Auto -> emptyList()
        arucoRange == ArucoRange.Auto && mode.families.any { it.info.sizedAruco } -> mode.families
        else -> return null
    }
    return DetectorOptions(
        families = families,
        strict = true,
        maxSide = MAX_SIDE,
        arucoIdCount = (arucoRange as? ArucoRange.Fixed)?.count ?: MAX_ID_COUNT,
        confirmFrames = IDENTIFY_CONFIRM_FRAMES,
    )
}

/**
 * The mode to switch to now, or null to keep the current one:
 * - Identify: lock once every clear reading is confirmed, with the ArUco ID
 *   range those readings need;
 * - locked: add families (auto-lock only) and widen the ID range from what the
 *   background pass confirms. The range never shrinks while locked.
 */
fun nextLock(mode: ScanMode, latest: DetectionResult?, probeLatest: DetectionResult?): ScanMode? {
    when (mode) {
        ScanMode.Identify -> {
            val families = familiesToLock(latest) ?: return null
            return ScanMode.Locked(families, LockHow.Auto, neededIdCount(latest) ?: MIN_ID_COUNT)
        }
        is ScanMode.Locked -> {
            var families = mode.families
            if (mode.how == LockHow.Auto) {
                val found = familiesToLock(probeLatest)
                if (found != null && !families.containsAll(found)) {
                    families = sortFamilies(families + found)
                }
            }
            val needed = neededIdCount(probeLatest, families) ?: MIN_ID_COUNT
            val idCount = maxOf(mode.idCount, needed)
            if (families == mode.families && idCount == mode.idCount) return null
            return mode.copy(families = families, idCount = idCount)
        }
    }
}
