package com.markercheck.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import com.markercheck.detection.DetectionResult
import com.markercheck.detection.ScanController

/**
 * Live camera preview. Feeds every analysed frame to [controller]
 * (ScanController.onFrame) while [active]; stops the camera otherwise. While
 * the controller holds a single read, it shows the picture as it was at the
 * read (view-sized, so the read's view coordinates line up).
 */
@Composable
expect fun CameraPreview(
    controller: ScanController,
    active: Boolean,
    torch: Boolean,
    /** Called with whether the camera has a flash unit, once known. */
    onHasTorch: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
)

interface CameraPermission {
    val granted: Boolean
    fun request()
    /** After the user blocked the dialog: the app's system settings page. */
    fun openSettings()
}

@Composable
expect fun rememberCameraPermission(): CameraPermission

/** A photo with the markers read from it (image pixels = result coordinates). */
class PhotoResult(val image: ImageBitmap, val result: DetectionResult)

interface PhotoPicker {
    /** Opens the system photo picker (no storage permission needed). */
    fun pick()

    /** Debug builds: reads the test image pushed with tools/push-test-image.sh. */
    fun readTestImage()
}

@Composable
expect fun rememberPhotoPicker(
    controller: ScanController,
    onResult: (PhotoResult) -> Unit,
    onError: (title: String, message: String) -> Unit,
): PhotoPicker

/** System back button / gesture while [enabled]. */
@Composable
expect fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit)

/** Status / navigation bar icon colours: light icons on dark content. */
@Composable
expect fun SystemBarIcons(lightIcons: Boolean)
