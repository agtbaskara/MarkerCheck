package com.markercheck.detection

import com.markercheck.platform.BackgroundWorker
import com.markercheck.platform.Pending
import com.markercheck.platform.isDebugBuild
import com.markercheck.platform.logInfo
import com.markercheck.platform.logWarn
import com.markercheck.platform.nowMillis
import com.markercheck.storage.HistorySource
import com.markercheck.storage.HistoryStore
import com.markercheck.storage.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.concurrent.Volatile
import kotlin.math.abs

/** Overlay status of a marker: decides its colour. */
enum class MarkerStatus { Confirmed, Pending, Ambiguous }

fun MarkerDetection.status(): MarkerStatus = when {
    ambiguous -> MarkerStatus.Ambiguous
    confirmed -> MarkerStatus.Confirmed
    else -> MarkerStatus.Pending
}

/** "ArUco 4×4 · ID 7", "ArUco 4×4 · ID 7 …" while confirming, or the ambiguous candidates. */
fun markerCaption(m: MarkerDetection, confirmFrames: Int): String {
    if (m.ambiguous) {
        return (listOf("Ambiguous:", readingLabel(m.reading)) + m.alternatives.map { readingLabel(it) })
            .joinToString("\n")
    }
    val label = readingLabel(m.reading)
    return if (m.confirmed) label else "$label …"
}

/** A marker of the newest camera frame, ready to draw. */
class LiveMarker(
    /** Corners [x0, y0, … x3, y3] in the camera view's pixel coordinates. */
    val viewQuad: FloatArray,
    val caption: String,
    val status: MarkerStatus,
)

class LiveFrame(val markers: List<LiveMarker>) {
    /**
     * Same captions, statuses and corners (within [tolerancePx]) as [other]: the
     * overlay would look the same, so publishing it would only cost a redraw.
     */
    fun looksLike(other: LiveFrame, tolerancePx: Float = 0.5f): Boolean {
        if (markers.size != other.markers.size) return false
        for (i in markers.indices) {
            val a = markers[i]
            val b = other.markers[i]
            if (a.caption != b.caption || a.status != b.status) return false
            for (k in a.viewQuad.indices) {
                if (abs(a.viewQuad[k] - b.viewQuad[k]) > tolerancePx) return false
            }
        }
        return true
    }

    companion object {
        val Empty = LiveFrame(emptyList())
    }
}

/**
 * Background Identify pass while locked: the probe detector, searching every
 * family with exact matching, starts on every PROBE_EVERY-th processed frame
 * (or the next one after it finishes, when it is slower) so a marker family
 * outside the lock can still be found.
 */
const val PROBE_EVERY = 6

/** A camera reading counts as a new History sighting after this long out of view. */
const val RESIGHT_AFTER_MS = 3000L

/**
 * Single read: after "Scan again", the marker just shown is not read again
 * until it has been out of view this long (one missed frame is not enough).
 */
const val SINGLE_READ_RELEASE_MS = 1000L

/**
 * While locked, an ambiguous marker the probe saw stays on screen as a warning
 * this long after the probe last saw it (the probe runs on every
 * PROBE_EVERY-th frame and, matching exact codes only, misses some).
 */
const val PROBE_WARNING_HOLD_MS = 1500L

/**
 * A probe-only ambiguous marker counts as read (History, single read) once the
 * probe has seen it this often, over at least CONFIRM_MS.
 */
const val PROBE_WARNING_READ_PASSES = 2

// One finished probe pass and the options it ran with.
private class ProbeRun(val options: DetectorOptions, val result: DetectionResult, val ms: Long)

// An ambiguous marker seen by the probe (key: ambiguityKey).
private class ProbeWarning(var marker: MarkerDetection, val since: Long, var seenAt: Long, var passes: Int)

/** Single read: the marker read, shown over the frozen camera picture. */
class SingleRead(
    val marker: MarkerDetection,
    /** Its corners in the camera view's pixel coordinates. */
    val viewQuad: FloatArray,
)

private const val PERF_LOG_MS = 2000L

/**
 * The scanner's state and per-frame work, shared by Android and iOS:
 * Identify/Scan mode and auto-lock, the background probe and its ambiguity
 * warnings, History sightings, single read and the live overlay.
 *
 * [onFrame] runs on the camera thread, one frame at a time. New detector
 * settings (mode or ID range changes from the UI) are applied there, before
 * the next frame is detected, so a result never comes from stale settings.
 */
class ScanController(
    private val settings: SettingsStore,
    private val history: HistoryStore,
) {
    private val detector = NativeMarkerDetector()
    private val probe = NativeMarkerDetector()
    private val probeWorker = BackgroundWorker("marker-probe")

    // The probe in flight, if any. Only one runs at a time, so the platform can
    // reuse one frame copy. Its options are applied on the probe thread.
    private var probeRun: Pending<ProbeRun>? = null
    private var probeConfigured: DetectorOptions? = null // probe thread only
    private val imageDetector = NativeMarkerDetector()

    private val _mode = MutableStateFlow<ScanMode>(ScanMode.Identify)
    val mode: StateFlow<ScanMode> = _mode.asStateFlow()

    private val _live = MutableStateFlow(LiveFrame.Empty)

    /** Markers of the newest frame, in view coordinates (camera thread → UI). */
    val live: StateFlow<LiveFrame> = _live.asStateFlow()

    private val _singleRead = MutableStateFlow<SingleRead?>(null)

    /** Single read: the marker read; detection pauses while this is set. */
    val singleRead: StateFlow<SingleRead?> = _singleRead.asStateFlow()

    // Single read: the marker shown last, ignored until it leaves the view.
    @Volatile private var heldKey: String? = null
    @Volatile private var heldSeenAt = 0L

    // Camera thread only.
    private var applied: DetectorOptions? = null
    private var appliedProbe: DetectorOptions? = null
    private var framesSinceProbe = 0
    private var probeLatest: DetectionResult? = null
    private var probeHadMarkers = false
    private var lastSummary = ""
    private var lastProbeSummary = ""
    private val lastSeen = HashMap<String, Long>()
    private val probeWarnings = HashMap<String, ProbeWarning>()
    private var perfSince = nowMillis()
    private var perfFrames = 0
    private var perfDetectMs = 0L
    private var perfProbeMs = 0L
    private var perfProbes = 0
    private var perfFrameMs = 0L

    fun setMode(mode: ScanMode) {
        _mode.value = mode
    }

    /** Single read switched on or off: start fresh (no prompt, nothing held). */
    fun resetSingleRead() {
        heldKey = null
        _singleRead.value = null
    }

    /** "Scan again": closes the single-read prompt and resumes detection. */
    fun resumeScanning() {
        val read = _singleRead.value ?: return
        heldKey = markerKey(read.marker.reading)
        heldSeenAt = nowMillis()
        _singleRead.value = null
    }

    /** ArUco IDs searched now: 0..n-1. */
    fun arucoIdCount(mode: ScanMode, range: ArucoRange): Int = effectiveIdCount(mode, range)

    /**
     * Processes one camera frame. [detect] runs a detector on the frame (the
     * platform knows the image format); [copyFrame] copies the frame for the
     * probe, which reads it on its own thread after this returns; [toView] maps
     * image corners to view pixels, or returns null while the preview is not
     * laid out.
     */
    fun onFrame(
        detect: (NativeMarkerDetector) -> DetectionResult,
        copyFrame: () -> ((NativeMarkerDetector) -> DetectionResult),
        toView: (FloatArray) -> FloatArray?,
    ) {
        val singleRead = settings.state.value.singleRead
        if (singleRead && _singleRead.value != null) return // prompt open: paused
        val mode = _mode.value
        val range = settings.state.value.arucoRange
        applyOptions(mode, range)
        val options = applied ?: return

        collectProbe()
        startProbe(copyFrame)

        val t0 = nowMillis()
        val detected = detect(detector)
        val t1 = nowMillis()

        nextLock(mode, detected, probeLatest)?.let { next ->
            if (_mode.compareAndSet(mode, next)) logInfo("[marker] mode: ${describe(next)}")
        }
        // Locked: warn about ambiguous markers the locked search cannot see.
        probeWarnings.values.removeAll { t1 - it.seenAt > PROBE_WARNING_HOLD_MS }
        val result = withAmbiguityWarnings(detected, probeWarnings.values.map { it.marker })
        if (singleRead) {
            if (readOne(result, options.confirmFrames, toView)) return
        } else {
            recordSightings(result, options.confirmFrames)
        }
        val frame = LiveFrame(
            result.markers.mapNotNull { m ->
                toView(m.corners)?.let { LiveMarker(it, markerCaption(m, options.confirmFrames), m.status()) }
            },
        )
        // A still marker gives (nearly) the same frame every time: skip the redraw.
        if (!frame.looksLike(_live.value)) _live.value = frame

        val summary = summarize(result)
        if (summary != lastSummary) {
            lastSummary = summary
            if (summary.isNotEmpty()) {
                logInfo("[marker] $summary (frame ${result.frameWidth}x${result.frameHeight})")
            }
        }
        if (isDebugBuild) logPerf(t1 - t0, nowMillis() - t0)
    }

    /** The camera stopped (tab switch, app in background): clear the overlay. */
    fun onCameraStopped() {
        _live.value = LiveFrame.Empty
    }

    /**
     * Reads markers in a still image (gallery photo): every family, exact
     * matching, full resolution, so the result does not depend on the camera's
     * current lock. Readings go to History.
     */
    fun detectPhoto(detect: (NativeMarkerDetector) -> DetectionResult): DetectionResult {
        val idCount = effectiveIdCount(_mode.value, settings.state.value.arucoRange)
        imageDetector.configure(
            DetectorOptions(
                families = emptyList(),
                strict = true,
                maxSide = 0, // photos can hold small markers
                arucoIdCount = idCount,
                confirmFrames = IDENTIFY_CONFIRM_FRAMES,
            ),
        )
        val result = inReadingOrder(detect(imageDetector))
        logInfo(
            "[marker] image: ${summarize(result).ifEmpty { "no markers" }} " +
                "(image ${result.frameWidth}x${result.frameHeight})",
        )
        // One image: every reading counts, an ambiguous one with all its candidates.
        result.markers.filter { it.confirmed || it.ambiguous }
            .forEach { history.recordCandidates(candidates(it), HistorySource.Photo) }
        return result
    }

    private fun applyOptions(mode: ScanMode, range: ArucoRange) {
        val options = detectorOptions(mode, range)
        if (options != applied) {
            detector.configure(options)
            applied = options
            lastSummary = ""
        }
        val probeOpts = probeOptions(mode, range)
        if (probeOpts != appliedProbe) {
            appliedProbe = probeOpts
            probeLatest = null
            probeHadMarkers = false
            probeWarnings.clear()
        }
    }

    // Starts the probe on a copy of this frame, if it is due and not running.
    private fun startProbe(copyFrame: () -> ((NativeMarkerDetector) -> DetectionResult)) {
        val options = appliedProbe ?: return
        framesSinceProbe += 1
        if (probeRun != null || framesSinceProbe < PROBE_EVERY) return
        framesSinceProbe = 0
        val frame = try {
            copyFrame()
        } catch (e: Exception) {
            logWarn("[marker] probe frame copy failed: ${e.message}")
            return
        }
        probeRun = probeWorker.start {
            if (options != probeConfigured) {
                probe.configure(options)
                probeConfigured = options
            }
            val p0 = nowMillis()
            val result = frame(probe)
            ProbeRun(options, result, nowMillis() - p0)
        }
    }

    // Takes a finished probe result, unless the options changed meanwhile.
    private fun collectProbe() {
        val run = probeRun ?: return
        if (!run.isDone) return
        probeRun = null
        val done = try {
            run.await()
        } catch (e: Exception) {
            logWarn("[marker] probe failed: ${e.message}")
            return
        }
        perfProbeMs += done.ms
        perfProbes += 1
        if (done.options == appliedProbe) onProbeResult(done.result)
    }

    // Keeps the newest probe result with markers in view (and one empty result
    // after markers leave), as the input for adding families / widening IDs.
    private fun onProbeResult(result: DetectionResult) {
        val now = nowMillis()
        for (m in result.markers) {
            if (!m.ambiguous) continue
            val w = probeWarnings.getOrPut(ambiguityKey(m)) { ProbeWarning(m, now, now, 0) }
            w.marker = m
            w.seenAt = now
            w.passes += 1
        }
        val hasMarkers = result.markers.isNotEmpty()
        if (!hasMarkers && !probeHadMarkers) return
        probeHadMarkers = hasMarkers
        probeLatest = result
        val summary = summarize(result)
        if (summary != lastProbeSummary) {
            lastProbeSummary = summary
            logInfo("[marker] probe: ${summary.ifEmpty { "none" }}")
        }
    }

    // Single read: takes the readable marker closest to the frame centre (the
    // centre of the preview too) and pauses. Readable: confirmed, or ambiguous
    // and seen steadily (the prompt then lists every candidate). The read goes
    // to History, an ambiguous one with every candidate. Returns true if read.
    private fun readOne(
        result: DetectionResult,
        confirmFrames: Int,
        toView: (FloatArray) -> FloatArray?,
    ): Boolean {
        val now = nowMillis()
        val held = heldKey
        if (held != null) {
            if (result.markers.any { markerKey(it.reading) == held }) {
                heldSeenAt = now
            } else if (now - heldSeenAt > SINGLE_READ_RELEASE_MS) {
                heldKey = null
            }
        }
        val cx = result.frameWidth / 2f
        val cy = result.frameHeight / 2f
        val best = result.markers
            .filter { m -> isReadable(m, confirmFrames) && markerKey(m.reading) != heldKey }
            .minByOrNull { m ->
                var x = 0f
                var y = 0f
                for (k in 0 until 4) {
                    x += m.corners[2 * k] / 4
                    y += m.corners[2 * k + 1] / 4
                }
                (x - cx) * (x - cx) + (y - cy) * (y - cy)
            } ?: return false
        val quad = toView(best.corners) ?: return false
        lastSeen[ambiguityKey(best)] = now
        history.recordCandidates(candidates(best), HistorySource.Camera)
        logInfo("[marker] single read: ${ambiguityKey(best)}${if (best.ambiguous) " (ambiguous)" else ""}")
        _live.value = LiveFrame.Empty
        _singleRead.value = SingleRead(best, quad)
        return true
    }

    // Records markers in History when they come into view (again).
    // An ambiguous one counts once seen steadily, with all its candidates.
    private fun recordSightings(result: DetectionResult, confirmFrames: Int) {
        val now = nowMillis()
        for (m in result.markers) {
            if (!isReadable(m, confirmFrames)) continue
            val prev = lastSeen.put(ambiguityKey(m), now)
            if (prev == null || now - prev > RESIGHT_AFTER_MS) history.recordCandidates(candidates(m), HistorySource.Camera)
        }
    }

    // Confirmed, or ambiguous and seen steadily (by the main detector or the probe).
    private fun isReadable(m: MarkerDetection, confirmFrames: Int): Boolean {
        if (m.confirmed) return true
        if (!m.ambiguous) return false
        if (m.steady && m.streak >= confirmFrames) return true
        val w = probeWarnings[ambiguityKey(m)] ?: return false
        return w.passes >= PROBE_WARNING_READ_PASSES && nowMillis() - w.since >= CONFIRM_MS
    }

    private fun candidates(m: MarkerDetection): List<MarkerReading> = listOf(m.reading) + m.alternatives

    private fun logPerf(detectMs: Long, frameMs: Long) {
        perfFrames += 1
        perfDetectMs += detectMs
        perfFrameMs += frameMs
        val now = nowMillis()
        if (now - perfSince >= PERF_LOG_MS) {
            val secs = (now - perfSince) / 1000.0
            val fps = (perfFrames / secs * 10).toLong() / 10.0
            val avg = (perfDetectMs * 10 / perfFrames) / 10.0
            val frame = (perfFrameMs * 10 / perfFrames) / 10.0
            val probe = if (perfProbes == 0) "" else " · probe ${(perfProbeMs * 10 / perfProbes) / 10.0} ms"
            logInfo("[perf] $fps fps processed · detect $avg ms · frame $frame ms$probe")
            perfSince = now
            perfFrames = 0
            perfDetectMs = 0
            perfFrameMs = 0
            perfProbeMs = 0
            perfProbes = 0
        }
    }

    private fun describe(mode: ScanMode): String = when (mode) {
        ScanMode.Identify -> "identify"
        is ScanMode.Locked -> "${mode.how.name.lowercase()} ${familiesLabel(mode.families)} · IDs 0–${mode.idCount - 1}"
    }
}
