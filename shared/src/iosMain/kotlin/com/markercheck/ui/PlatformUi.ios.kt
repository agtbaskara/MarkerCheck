package com.markercheck.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.ComposeUIViewController
import com.markercheck.detection.ScanController
import com.markercheck.platform.createKeyValueStore
import kotlinx.coroutines.MainScope
import platform.UIKit.UIViewController

/*
 * iOS: the shared UI runs as is; the camera (AVFoundation) and the photo
 * picker (PHPickerViewController) are still to do. See README, "iOS".
 */

@Composable
actual fun CameraPreview(
    controller: ScanController,
    active: Boolean,
    torch: Boolean,
    onHasTorch: (Boolean) -> Unit,
    modifier: Modifier,
) {
    Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        Text("Camera not available on iOS yet", color = Color.White)
    }
}

@Composable
actual fun rememberCameraPermission(): CameraPermission = remember {
    object : CameraPermission {
        override val granted = true
        override fun request() {}
        override fun openSettings() {}
    }
}

@Composable
actual fun rememberPhotoPicker(
    controller: ScanController,
    onResult: (PhotoResult) -> Unit,
    onError: (title: String, message: String) -> Unit,
): PhotoPicker = remember {
    object : PhotoPicker {
        override fun pick() = onError("Not available yet", "Reading photos is not implemented on iOS yet.")
        override fun readTestImage() = pick()
    }
}

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {
    // iOS has no system back button; the photo result has its own close button.
}

@Composable
actual fun SystemBarIcons(lightIcons: Boolean) {
    // To do: UIStatusBarStyle via the hosting view controller.
}

private val graph by lazy { AppGraph(createKeyValueStore(), MainScope()) }

/** Entry point for the Swift app (iosApp/iosApp/ContentView.swift). */
@Suppress("FunctionName", "unused")
fun MainViewController(): UIViewController = ComposeUIViewController { MarkerCheckApp(graph) }
