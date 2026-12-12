package com.markercheck.detection

/**
 * One instance of the shared C++ detector (cpp/MarkerDetector.*), which keeps
 * its own confirmation streaks. The platform code adds the image entry points
 * (Android: camera Y plane and Bitmap; iOS: CVPixelBuffer, to do).
 */
expect class NativeMarkerDetector() {
    /** Applies options; resets confirmation streaks when they change. */
    fun configure(options: DetectorOptions)

    /** Frees the native detector. The instance must not be used afterwards. */
    fun close()
}

/** OpenCV version linked into the native library. */
expect val openCvVersion: String
