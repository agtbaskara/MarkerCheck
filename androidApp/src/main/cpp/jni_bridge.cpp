// JNI glue between Kotlin (shared/src/androidMain: com.markercheck.detection.NativeBridge)
// and the shared detection core in ../../../../cpp. No detection logic here:
// it wraps image memory as a cv::Mat (no copy) and flattens the results.
//
// Result layout (FloatArray), per call:
//   [count, then per marker: family, id, streak, confirmed(0/1), steady(0/1),
//    x0, y0, x1, y1, x2, y2, x3, y3, altCount, (altFamily, altId) * altCount]
// Family = index into markercheck::kAllFamilies (same order as the Kotlin enum).
#include <jni.h>
#include <android/bitmap.h>
#include <android/log.h>

#include <memory>
#include <mutex>
#include <vector>

#include <opencv2/core/version.hpp>
#include <opencv2/imgproc.hpp>

#include "MarkerDetector.hpp"

namespace {

using markercheck::Detection;
using markercheck::Family;
using markercheck::kAllFamilies;

struct Handle {
  markercheck::MarkerDetector detector;
  std::mutex mutex;  // configure() comes from the UI thread, detect() from the camera thread
  cv::Mat gray;      // reused for photos
};

Handle* fromLong(jlong h) { return reinterpret_cast<Handle*>(h); }

int familyIndex(Family f) {
  for (size_t i = 0; i < kAllFamilies.size(); ++i) {
    if (kAllFamilies[i] == f) return static_cast<int>(i);
  }
  return -1;
}

jfloatArray toArray(JNIEnv* env, const std::vector<Detection>& detections) {
  std::vector<float> out;
  out.reserve(1 + detections.size() * 16);
  out.push_back(static_cast<float>(detections.size()));
  for (const auto& d : detections) {
    out.push_back(static_cast<float>(familyIndex(d.family)));
    out.push_back(static_cast<float>(d.id));
    out.push_back(static_cast<float>(d.streak));
    out.push_back(d.confirmed ? 1.f : 0.f);
    out.push_back(d.steady ? 1.f : 0.f);
    for (const auto& p : d.corners) {
      out.push_back(p.x);
      out.push_back(p.y);
    }
    out.push_back(static_cast<float>(d.alternatives.size()));
    for (const auto& a : d.alternatives) {
      out.push_back(static_cast<float>(familyIndex(a.family)));
      out.push_back(static_cast<float>(a.id));
    }
  }
  jfloatArray arr = env->NewFloatArray(static_cast<jsize>(out.size()));
  if (arr != nullptr) env->SetFloatArrayRegion(arr, 0, static_cast<jsize>(out.size()), out.data());
  return arr;
}

void throwIllegalArgument(JNIEnv* env, const char* message) {
  jclass cls = env->FindClass("java/lang/IllegalArgumentException");
  if (cls != nullptr) env->ThrowNew(cls, message);
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL Java_com_markercheck_detection_NativeBridge_create(JNIEnv*, jclass) {
  return reinterpret_cast<jlong>(new Handle());
}

JNIEXPORT void JNICALL Java_com_markercheck_detection_NativeBridge_destroy(JNIEnv*, jclass, jlong h) {
  delete fromLong(h);
}

JNIEXPORT jstring JNICALL Java_com_markercheck_detection_NativeBridge_openCvVersion(JNIEnv* env, jclass) {
  return env->NewStringUTF(CV_VERSION);
}

JNIEXPORT void JNICALL Java_com_markercheck_detection_NativeBridge_configure(
    JNIEnv* env, jclass, jlong h, jintArray families, jboolean strict, jint maxSide, jint arucoIdCount,
    jint confirmFrames, jint confirmMs) {
  markercheck::DetectorConfig config;
  const jsize n = env->GetArrayLength(families);
  std::vector<jint> idx(static_cast<size_t>(n));
  env->GetIntArrayRegion(families, 0, n, idx.data());
  for (jint i : idx) {
    if (i < 0 || i >= static_cast<jint>(kAllFamilies.size())) {
      throwIllegalArgument(env, "configure: unknown family index");
      return;
    }
    config.families.push_back(kAllFamilies[static_cast<size_t>(i)]);
  }
  config.strict = strict;
  config.maxSide = maxSide > 0 ? maxSide : 0;
  config.arucoIdCount = arucoIdCount;
  config.confirmFrames = confirmFrames;
  config.confirmMs = confirmMs;
  Handle* handle = fromLong(h);
  std::lock_guard<std::mutex> lock(handle->mutex);
  handle->detector.configure(config);
}

// Camera frame: the Y (luminance) plane of a YUV_420_888 image, a direct ByteBuffer.
JNIEXPORT jfloatArray JNICALL Java_com_markercheck_detection_NativeBridge_detectGray(
    JNIEnv* env, jclass, jlong h, jobject buffer, jint width, jint height, jint rowStride, jboolean once) {
  auto* data = static_cast<uint8_t*>(env->GetDirectBufferAddress(buffer));
  const jlong capacity = env->GetDirectBufferCapacity(buffer);
  if (data == nullptr || width <= 0 || height <= 0 || rowStride < width ||
      capacity < static_cast<jlong>(rowStride) * (height - 1) + width) {
    throwIllegalArgument(env, "detectGray: unexpected Y plane layout");
    return nullptr;
  }
  const cv::Mat gray(height, width, CV_8UC1, data, static_cast<size_t>(rowStride));
  Handle* handle = fromLong(h);
  std::lock_guard<std::mutex> lock(handle->mutex);
  if (once) return toArray(env, handle->detector.detectOnce(gray));
  return toArray(env, handle->detector.detect(gray));
}

// Still image (photo or debug test image): an ARGB_8888 Bitmap, read once
// without touching confirmation streaks.
JNIEXPORT jfloatArray JNICALL Java_com_markercheck_detection_NativeBridge_detectBitmap(
    JNIEnv* env, jclass, jlong h, jobject bitmap) {
  AndroidBitmapInfo info;
  if (AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS ||
      info.format != ANDROID_BITMAP_FORMAT_RGBA_8888) {
    throwIllegalArgument(env, "detectBitmap: expected an ARGB_8888 bitmap");
    return nullptr;
  }
  void* pixels = nullptr;
  if (AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS) {
    throwIllegalArgument(env, "detectBitmap: cannot lock pixels");
    return nullptr;
  }
  Handle* handle = fromLong(h);
  jfloatArray result = nullptr;
  {
    std::lock_guard<std::mutex> lock(handle->mutex);
    const cv::Mat rgba(static_cast<int>(info.height), static_cast<int>(info.width), CV_8UC4, pixels, info.stride);
    cv::cvtColor(rgba, handle->gray, cv::COLOR_RGBA2GRAY);
    AndroidBitmap_unlockPixels(env, bitmap);
    result = toArray(env, handle->detector.detectOnce(handle->gray));
  }
  return result;
}

}  // extern "C"
