package com.markercheck.detection

/**
 * iOS: not linked yet. The plan (README, "iOS"): build cpp/ with the OpenCV
 * iOS xcframework, expose it through a small C header (cinterop does not read
 * C++), and detect on the camera's CVPixelBuffer luminance plane, as on Android.
 * Until then this detector finds nothing.
 */
actual class NativeMarkerDetector actual constructor() {
    private var strict = true

    actual fun configure(options: DetectorOptions) {
        strict = options.strict
    }

    /** Placeholder for the CVPixelBuffer entry point. */
    fun detectNothing(width: Int, height: Int): DetectionResult = DetectionResult(width, height, strict, emptyList())

    actual fun close() {}
}

actual val openCvVersion: String = "not linked (iOS port to do)"
