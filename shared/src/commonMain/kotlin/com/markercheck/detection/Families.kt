package com.markercheck.detection

enum class MarkerSystem { Aruco, AprilTag }

class FamilyInfo(
    val family: MarkerFamily,
    val label: String,
    /** Marker system, for grouping in the picker. */
    val system: MarkerSystem,
    /** Bit grid size; families sharing a grid can be confused without strict mode. */
    val grid: String,
    /** ArUco NxN families whose searched ID range is configurable. */
    val sizedAruco: Boolean,
    /** Subtitle in the family picker. */
    val detail: String = "$grid grid",
)

val FAMILIES: List<FamilyInfo> = listOf(
    FamilyInfo(MarkerFamily.Aruco4x4, "ArUco 4×4", MarkerSystem.Aruco, "4×4", true),
    FamilyInfo(MarkerFamily.Aruco5x5, "ArUco 5×5", MarkerSystem.Aruco, "5×5", true),
    FamilyInfo(MarkerFamily.Aruco6x6, "ArUco 6×6", MarkerSystem.Aruco, "6×6", true),
    FamilyInfo(MarkerFamily.Aruco7x7, "ArUco 7×7", MarkerSystem.Aruco, "7×7", true),
    FamilyInfo(MarkerFamily.ArucoOriginal, "ArUco Original", MarkerSystem.Aruco, "5×5", false),
    FamilyInfo(MarkerFamily.ArucoMip36h12, "ArUco MIP 36h12", MarkerSystem.Aruco, "6×6", false),
    FamilyInfo(MarkerFamily.AprilTag16h5, "AprilTag 16h5", MarkerSystem.AprilTag, "4×4", false),
    FamilyInfo(MarkerFamily.AprilTag25h9, "AprilTag 25h9", MarkerSystem.AprilTag, "5×5", false),
    FamilyInfo(MarkerFamily.AprilTag36h10, "AprilTag 36h10", MarkerSystem.AprilTag, "6×6", false),
    FamilyInfo(MarkerFamily.AprilTag36h11, "AprilTag 36h11", MarkerSystem.AprilTag, "6×6", false),
    // AprilTag 3: each has its own layout, so none shares a grid with another family.
    FamilyInfo(MarkerFamily.TagStandard41h12, "AprilTag Standard 41h12", MarkerSystem.AprilTag, "standard41h12", false, "AprilTag 3 · 9×9 tag"),
    FamilyInfo(MarkerFamily.TagStandard52h13, "AprilTag Standard 52h13", MarkerSystem.AprilTag, "standard52h13", false, "AprilTag 3 · 10×10 tag"),
    FamilyInfo(MarkerFamily.TagCircle21h7, "AprilTag Circle 21h7", MarkerSystem.AprilTag, "circle21h7", false, "AprilTag 3 · round, 9×9"),
    FamilyInfo(MarkerFamily.TagCircle49h12, "AprilTag Circle 49h12", MarkerSystem.AprilTag, "circle49h12", false, "AprilTag 3 · round, 11×11"),
    FamilyInfo(MarkerFamily.TagCustom48h12, "AprilTag Custom 48h12", MarkerSystem.AprilTag, "custom48h12", false, "AprilTag 3 · 10×10 tag"),
)

/** ID ranges selectable for ArUco NxN families (searched IDs are 0..n-1). */
val ARUCO_ID_COUNTS: List<Int> = listOf(50, 100, 250, 1000)

val MarkerFamily.info: FamilyInfo get() = FAMILIES.first { it.family == this }

val MarkerFamily.label: String get() = info.label

/** Full list, e.g. "ArUco 4×4 + AprilTag 36h11" (screen readers, logs). */
fun familiesLabel(families: List<MarkerFamily>): String = families.joinToString(" + ") { it.label }

private val SYSTEM_PREFIX = Regex("^(ArUco|AprilTag) ")

/** Label without the system name: "4×4", "36h11", "MIP 36h12". */
fun FamilyInfo.shortLabel(): String = label.replace(SYSTEM_PREFIX, "")

/**
 * Short one-line summary for small spaces:
 * "ArUco 4×4", "ArUco 4×4 + 5×5", "ArUco 6×6 + AprilTag 36h11", "3 families".
 */
fun familiesShortLabel(families: List<MarkerFamily>): String {
    if (families.isEmpty()) return "No families"
    if (families.size > 2) return "${families.size} families"
    val a = families[0].info
    val b = families.getOrNull(1)?.info ?: return a.label
    // Same system: name it once.
    return if (a.system == b.system) "${a.label} + ${b.shortLabel()}" else "${a.label} + ${b.label}"
}

/** "ArUco 4×4 · ID 7" */
fun readingLabel(family: MarkerFamily, id: Int): String = "${family.label} · ID $id"

fun readingLabel(r: MarkerReading): String = readingLabel(r.family, r.id)
