package com.markercheck.detection

import android.graphics.Bitmap
import androidx.camera.core.ImageProxy
import java.nio.ByteBuffer

/**
 * JNI entry points of libmarkercheck.so (androidApp/src/main/cpp/jni_bridge.cpp).
 * Results come back as one flat FloatArray; see [decodeResult].
 */
internal object NativeBridge {
    init {
        System.loadLibrary("markercheck")
    }

    @JvmStatic external fun create(): Long

    @JvmStatic external fun destroy(handle: Long)

    @JvmStatic external fun openCvVersion(): String

    @JvmStatic external fun configure(
        handle: Long,
        families: IntArray,
        strict: Boolean,
        maxSide: Int,
        arucoIdCount: Int,
        confirmFrames: Int,
        confirmMs: Int,
    )

    @JvmStatic external fun detectGray(
        handle: Long,
        buffer: ByteBuffer,
        width: Int,
        height: Int,
        rowStride: Int,
        once: Boolean,
    ): FloatArray

    @JvmStatic external fun detectBitmap(handle: Long, bitmap: Bitmap): FloatArray
}

actual class NativeMarkerDetector actual constructor() {
    private var handle = NativeBridge.create()
    private var strict = true

    actual fun configure(options: DetectorOptions) {
        strict = options.strict
        NativeBridge.configure(
            handle,
            options.families.map { it.ordinal }.toIntArray(),
            options.strict,
            options.maxSide,
            options.arucoIdCount,
            options.confirmFrames,
            options.confirmMs,
        )
    }

    /**
     * Detects on the luminance (Y) plane of a YUV_420_888 camera image, without
     * copying it. Corners are in the image buffer's pixel coordinates.
     */
    fun detect(image: ImageProxy): DetectionResult {
        val y = image.planes[0]
        require(y.pixelStride == 1) { "Y plane pixelStride ${y.pixelStride}" }
        val data = NativeBridge.detectGray(handle, y.buffer, image.width, image.height, y.rowStride, false)
        return decodeResult(data, image.width, image.height, strict)
    }

    /** Detects on a gray image in a direct buffer (a copied Y plane, see [GrayFrameCopy]). */
    fun detect(gray: ByteBuffer, width: Int, height: Int, rowStride: Int): DetectionResult {
        val data = NativeBridge.detectGray(handle, gray, width, height, rowStride, false)
        return decodeResult(data, width, height, strict)
    }

    /** Detects once (no streaks) in an ARGB_8888 bitmap, e.g. a photo. */
    fun detect(bitmap: Bitmap): DetectionResult {
        val data = NativeBridge.detectBitmap(handle, bitmap)
        return decodeResult(data, bitmap.width, bitmap.height, strict)
    }

    actual fun close() {
        if (handle != 0L) {
            NativeBridge.destroy(handle)
            handle = 0L
        }
    }
}

actual val openCvVersion: String by lazy { NativeBridge.openCvVersion() }

private val FAMILY_BY_INDEX = MarkerFamily.entries

/** Flat native result → DetectionResult (layout documented in jni_bridge.cpp). */
internal fun decodeResult(d: FloatArray, width: Int, height: Int, strict: Boolean): DetectionResult {
    var i = 0
    fun next(): Float = d[i++]
    val count = next().toInt()
    val markers = ArrayList<MarkerDetection>(count)
    repeat(count) {
        val family = FAMILY_BY_INDEX[next().toInt()]
        val id = next().toInt()
        val streak = next().toInt()
        val confirmed = next() != 0f
        val steady = next() != 0f
        val corners = FloatArray(8) { next() }
        val alternatives = List(next().toInt()) { MarkerReading(FAMILY_BY_INDEX[next().toInt()], next().toInt()) }
        markers += MarkerDetection(family, id, corners, alternatives, streak, confirmed, steady)
    }
    return DetectionResult(width, height, strict, markers)
}

/**
 * A reusable copy of a camera frame's Y plane, for a detector that runs after
 * the camera has taken the frame back (the probe). Holds one frame: copy again
 * only once the previous copy is no longer read.
 */
class GrayFrameCopy {
    private var buffer: ByteBuffer? = null

    /** Copies [image]'s Y plane; the result runs a detector on the copy. */
    fun copy(image: ImageProxy): (NativeMarkerDetector) -> DetectionResult {
        val y = image.planes[0]
        require(y.pixelStride == 1) { "Y plane pixelStride ${y.pixelStride}" }
        val src = y.buffer.duplicate().apply { rewind() }
        val dst = buffer?.takeIf { it.capacity() >= src.remaining() }
            ?: ByteBuffer.allocateDirect(src.remaining()).also { buffer = it }
        dst.clear()
        dst.put(src)
        val width = image.width
        val height = image.height
        val rowStride = y.rowStride
        return { it.detect(dst, width, height, rowStride) }
    }
}
