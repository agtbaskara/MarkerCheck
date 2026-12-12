package com.markercheck.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.provider.Settings
import android.util.Size
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.markercheck.detection.GrayFrameCopy
import com.markercheck.detection.ScanController
import com.markercheck.platform.logWarn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.util.concurrent.Executors

/** Camera frames are requested at about this size (16:9) and downscaled to 640 px for detection. */
private val ANALYSIS_SIZE = Size(1280, 720)

/** Photos are scaled down to at most this many pixels per side. */
private const val PHOTO_MAX_SIDE = 2000

/** Debug test image in the app's private files (tools/push-test-image.sh). */
private const val TEST_IMAGE = "test.jpg"

@Composable
actual fun CameraPreview(
    controller: ScanController,
    active: Boolean,
    torch: Boolean,
    onHasTorch: (Boolean) -> Unit,
    modifier: Modifier,
) {
    // Single read: the preview picture at the moment of the read, shown in
    // place of the live preview until "Scan again". Same size as the view, so
    // the read's view coordinates line up with it.
    var frozen by remember { mutableStateOf<ImageBitmap?>(null) }
    var previewView by remember { mutableStateOf<PreviewView?>(null) }
    LaunchedEffect(controller) {
        controller.singleRead.collect { read ->
            frozen = if (read == null) null else previewView?.bitmap?.asImageBitmap()
        }
    }

    if (!active) {
        Box(modifier.background(Color.Black)) {
            frozen?.let { Image(it, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
        }
        return
    }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val hasTorchCallback by rememberUpdatedState(onHasTorch)
    val camera = remember {
        LifecycleCameraController(context).apply {
            cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
            setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
            val sixteenByNine = AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY
            previewResolutionSelector = ResolutionSelector.Builder().setAspectRatioStrategy(sixteenByNine).build()
            imageAnalysisResolutionSelector = ResolutionSelector.Builder()
                .setAspectRatioStrategy(sixteenByNine)
                .setResolutionStrategy(
                    ResolutionStrategy(ANALYSIS_SIZE, ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER),
                )
                .build()
            imageAnalysisBackpressureStrategy = ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST
            imageAnalysisOutputImageFormat = ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888
        }
    }

    DisposableEffect(lifecycleOwner) {
        val executor = Executors.newSingleThreadExecutor()
        val mainExecutor = ContextCompat.getMainExecutor(context)
        var torchReported = false
        camera.setImageAnalysisAnalyzer(
            executor,
            object : ImageAnalysis.Analyzer {
                private val frameCopy = GrayFrameCopy()

                // Sensor → PreviewView pixels, from CameraX (view-referenced analyzer).
                @Volatile private var sensorToView: Matrix? = null

                override fun getTargetCoordinateSystem(): Int = ImageAnalysis.COORDINATE_SYSTEM_VIEW_REFERENCED

                override fun updateTransform(matrix: Matrix?) {
                    sensorToView = matrix?.let { Matrix(it) }
                }

                override fun analyze(image: ImageProxy) {
                    try {
                        if (!torchReported) {
                            torchReported = true
                            mainExecutor.execute { hasTorchCallback(camera.cameraInfo?.hasFlashUnit() == true) }
                        }
                        // Image buffer → view: undo sensor → buffer, then sensor → view.
                        val bufferToView = sensorToView?.let { s ->
                            Matrix().apply {
                                image.imageInfo.sensorToBufferTransformMatrix.invert(this)
                                postConcat(s)
                            }
                        }
                        controller.onFrame(
                            detect = { it.detect(image) },
                            copyFrame = { frameCopy.copy(image) },
                            toView = { corners ->
                                bufferToView?.let { m -> corners.copyOf().also { m.mapPoints(it) } }
                            },
                        )
                    } catch (e: Exception) {
                        logWarn("[marker] detect failed: ${e.message}")
                    } finally {
                        image.close()
                    }
                }
            },
        )
        camera.bindToLifecycle(lifecycleOwner)
        // Clear the overlay when the app goes to the background (camera stops).
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) controller.onCameraStopped()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            camera.clearImageAnalysisAnalyzer()
            camera.unbind()
            executor.shutdown()
            controller.onCameraStopped()
        }
    }

    LaunchedEffect(torch) { camera.enableTorch(torch) }

    Box(modifier) {
        AndroidView(
            factory = { ctx ->
                PreviewView(ctx).apply {
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                    this.controller = camera
                }.also { previewView = it }
            },
            onRelease = { if (previewView === it) previewView = null },
            modifier = Modifier.fillMaxSize(),
        )
        frozen?.let { Image(it, contentDescription = "Camera picture at the read", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
    }
}

@Composable
actual fun rememberCameraPermission(): CameraPermission {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    fun check() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var granted by remember { mutableStateOf(check()) }
    var asked by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        asked = true
    }
    // The user may grant it in the system settings: check again on return.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) granted = check() }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    return object : CameraPermission {
        override val granted: Boolean get() = granted

        override fun request() {
            val activity = context.findActivity()
            // Denied and "don't ask again" (or denied twice): only Settings can grant it.
            val blocked = asked && activity != null &&
                !activity.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)
            if (blocked) openSettings() else launcher.launch(Manifest.permission.CAMERA)
        }

        override fun openSettings() {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}

@Composable
actual fun rememberPhotoPicker(
    controller: ScanController,
    onResult: (PhotoResult) -> Unit,
    onError: (title: String, message: String) -> Unit,
): PhotoPicker {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val resultCallback by rememberUpdatedState(onResult)
    val errorCallback by rememberUpdatedState(onError)

    fun read(errorTitle: String, hint: String = "", load: () -> Bitmap) {
        scope.launch {
            try {
                val (bitmap, result) = withContext(Dispatchers.Default) {
                    val bitmap = load()
                    bitmap to controller.detectPhoto { it.detect(bitmap) }
                }
                resultCallback(PhotoResult(bitmap.asImageBitmap(), result))
            } catch (e: Exception) {
                logWarn("[marker] image failed: ${e.message}")
                errorCallback(errorTitle, (e.message ?: e.toString()) + hint)
            }
        }
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            read("Could not read this photo") { decodePhoto { context.contentResolver.openInputStream(uri)!! } }
        }
    }

    return remember(launcher) {
        object : PhotoPicker {
            override fun pick() {
                launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }

            override fun readTestImage() {
                val file = File(context.filesDir, TEST_IMAGE)
                read(
                    "Test image failed",
                    "\n\nPush one with:\ntools/push-test-image.sh marker.png\n(→ ${file.path})",
                ) {
                    check(file.exists()) { "No test image" }
                    decodePhoto { file.inputStream() }
                }
            }
        }
    }
}

/**
 * Decodes an image to an upright ARGB_8888 bitmap, at most PHOTO_MAX_SIDE per
 * side: subsampled while decoding, EXIF orientation applied.
 */
private fun decodePhoto(open: () -> InputStream): Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    open().use { BitmapFactory.decodeStream(it, null, bounds) }
    require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Not an image" }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= PHOTO_MAX_SIDE) sample *= 2
    val decoded = open().use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        })
    } ?: error("Cannot decode the image")
    val orientation = try {
        open().use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
    } catch (_: Exception) {
        ExifInterface.ORIENTATION_NORMAL
    }
    val scale = minOf(1f, PHOTO_MAX_SIDE.toFloat() / maxOf(decoded.width, decoded.height))
    val m = Matrix().apply {
        postScale(scale, scale)
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { postRotate(90f); postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { postRotate(270f); postScale(-1f, 1f) }
        }
    }
    val upright = if (m.isIdentity) decoded else Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true)
    return if (upright.config == Bitmap.Config.ARGB_8888) upright else upright.copy(Bitmap.Config.ARGB_8888, false)
}

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {
    BackHandler(enabled, onBack)
}

@Composable
actual fun SystemBarIcons(lightIcons: Boolean) {
    val view = LocalView.current
    val activity = LocalContext.current.findActivity() ?: return
    SideEffect {
        WindowCompat.getInsetsController(activity.window, view).apply {
            isAppearanceLightStatusBars = !lightIcons
            isAppearanceLightNavigationBars = !lightIcons
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
