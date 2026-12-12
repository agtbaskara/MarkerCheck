#include "AprilTag3.hpp"

#include <algorithm>
#include <array>
#include <mutex>

extern "C" {
#include "apriltag.h"
#include "common/homography.h"
#include "common/image_types.h"
#include "common/zarray.h"
#include "tagCircle21h7.h"
#include "tagCircle49h12.h"
#include "tagCustom48h12.h"
#include "tagStandard41h12.h"
#include "tagStandard52h13.h"
}

namespace markercheck {

namespace {

// Bits the library may correct, fixed per family: its decode table holds every
// code with up to this many flipped bits, at 16 bytes per entry, 3x oversized.
// With 1 bit the large families would need 100-160 MB each, so they match
// exactly (2-3 MB); the two small ones correct 1 bit when not strict.
int bitsCorrected(Family f) {
  return (f == Family::TagStandard41h12 || f == Family::TagCircle21h7) ? 1 : 0;
}

apriltag_family_t* createFamily(Family f) {
  switch (f) {
    case Family::TagStandard41h12: return tagStandard41h12_create();
    case Family::TagStandard52h13: return tagStandard52h13_create();
    case Family::TagCircle21h7: return tagCircle21h7_create();
    case Family::TagCircle49h12: return tagCircle49h12_create();
    case Family::TagCustom48h12: return tagCustom48h12_create();
    default: return nullptr;
  }
}

// Families and their decode tables are built once, on first use, and shared
// by every detector (the live one, the background pass and photos): the
// tables are only read while detecting. They live as long as the process.
struct SharedFamily {
  Family family;
  apriltag_family_t* tf = nullptr;
};

std::mutex& familiesMutex() {
  static std::mutex m;
  return m;
}

std::vector<SharedFamily>& sharedFamilies() {
  static std::vector<SharedFamily> families;
  return families;
}

}  // namespace

struct AprilTag3Detector::Impl {
  apriltag_detector_t* td = nullptr;
  // Library family pointer -> our family, for the readings.
  std::vector<std::pair<const apriltag_family_t*, Family>> byPointer;

  Impl() {
    td = apriltag_detector_create();
    // Frames are already downscaled (DetectorConfig::maxSide), and the
    // library finds the tag's inner border, only about half the tag wide:
    // no further decimation, so small tags are still found.
    td->quad_decimate = 1.0f;
    td->quad_sigma = 0.0f;
    td->nthreads = 2;
    td->refine_edges = true;
    td->decode_sharpening = 0.25;
  }

  ~Impl() {
    // The families are shared: detach them so destroy() does not free their tables.
    zarray_clear(td->tag_families);
    apriltag_detector_destroy(td);
  }
};

AprilTag3Detector::AprilTag3Detector() : impl_(std::make_unique<Impl>()) {}

AprilTag3Detector::~AprilTag3Detector() = default;

void AprilTag3Detector::setFamilies(const std::vector<Family>& families) {
  std::vector<Family> wanted;
  for (Family f : families) {
    if (isAprilTag3(f)) wanted.push_back(f);
  }
  if (wanted == families_) return;
  families_ = wanted;

  zarray_clear(impl_->td->tag_families);
  impl_->byPointer.clear();
  std::lock_guard<std::mutex> lock(familiesMutex());
  auto& shared = sharedFamilies();
  for (Family f : families_) {
    auto it = std::find_if(shared.begin(), shared.end(), [&](const SharedFamily& s) { return s.family == f; });
    if (it == shared.end()) {
      apriltag_family_t* tf = createFamily(f);
      if (tf == nullptr) continue;
      shared.push_back({f, tf});
      it = shared.end() - 1;
      // First use: builds the decode table (stored in the family).
      apriltag_detector_add_family_bits(impl_->td, tf, bitsCorrected(f));
    } else {
      // Table already built: this only adds the family to the detector.
      apriltag_detector_add_family_bits(impl_->td, it->tf, bitsCorrected(f));
    }
    impl_->byPointer.emplace_back(it->tf, f);
  }
}

void AprilTag3Detector::detect(const cv::Mat& gray, bool strict, float scaleBack, std::vector<Detection>& out) {
  if (families_.empty() || gray.empty() || gray.type() != CV_8UC1) return;
  // A view over the caller's pixels; the library only reads them (quad_sigma
  // is 0, so it does not blur in place).
  image_u8_t im{gray.cols, gray.rows, static_cast<int32_t>(gray.step[0]), const_cast<uint8_t*>(gray.data)};
  zarray_t* dets = apriltag_detector_detect(impl_->td, &im);
  if (dets == nullptr) return;

  for (int i = 0; i < zarray_size(dets); ++i) {
    apriltag_detection_t* det = nullptr;
    zarray_get(dets, i, &det);
    if (det == nullptr || (strict && det->hamming > 0)) continue;
    auto fam = std::find_if(impl_->byPointer.begin(), impl_->byPointer.end(),
                            [&](const auto& p) { return p.first == det->family; });
    if (fam == impl_->byPointer.end()) continue;

    Detection d{fam->second, det->id, {}, {}, 1, false};
    // The homography maps tag coordinates (+-1 = the inner border the library
    // found) to the image. The printed tag spans total_width / width_at_border
    // times that, so project its outer corners, top-left first, clockwise.
    const double s = static_cast<double>(det->family->total_width) / det->family->width_at_border;
    static constexpr std::array<std::array<double, 2>, 4> kCorners = {{{-1, -1}, {1, -1}, {1, 1}, {-1, 1}}};
    for (int c = 0; c < 4; ++c) {
      double x = 0, y = 0;
      homography_project(det->H, kCorners[c][0] * s, kCorners[c][1] * s, &x, &y);
      d.corners[c] = cv::Point2f(static_cast<float>(x), static_cast<float>(y)) * scaleBack;
    }
    out.push_back(std::move(d));
  }
  apriltag_detections_destroy(dets);
}

}  // namespace markercheck
