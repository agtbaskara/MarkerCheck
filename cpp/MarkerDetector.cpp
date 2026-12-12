#include "MarkerDetector.hpp"

#include "AprilTag3.hpp"

#include <algorithm>
#include <cmath>

#include <opencv2/imgproc.hpp>

namespace markercheck {

namespace {

// Smallest predefined ArUco dictionary of one grid that holds `idCount` IDs.
// A smaller dictionary means fewer valid codewords, so fewer false positives.
cv::aruco::PredefinedDictionaryType arucoSized(int idCount, cv::aruco::PredefinedDictionaryType d50,
                                               cv::aruco::PredefinedDictionaryType d100,
                                               cv::aruco::PredefinedDictionaryType d250,
                                               cv::aruco::PredefinedDictionaryType d1000) {
  if (idCount <= 50) return d50;
  if (idCount <= 100) return d100;
  if (idCount <= 250) return d250;
  return d1000;
}

// OpenCV dictionary to search for one family.
cv::aruco::PredefinedDictionaryType dictionaryFor(Family family, int arucoIdCount) {
  using D = cv::aruco::PredefinedDictionaryType;
  switch (family) {
    case Family::Aruco4x4:
      return arucoSized(arucoIdCount, D::DICT_4X4_50, D::DICT_4X4_100, D::DICT_4X4_250, D::DICT_4X4_1000);
    case Family::Aruco5x5:
      return arucoSized(arucoIdCount, D::DICT_5X5_50, D::DICT_5X5_100, D::DICT_5X5_250, D::DICT_5X5_1000);
    case Family::Aruco6x6:
      return arucoSized(arucoIdCount, D::DICT_6X6_50, D::DICT_6X6_100, D::DICT_6X6_250, D::DICT_6X6_1000);
    case Family::Aruco7x7:
      return arucoSized(arucoIdCount, D::DICT_7X7_50, D::DICT_7X7_100, D::DICT_7X7_250, D::DICT_7X7_1000);
    case Family::ArucoOriginal: return D::DICT_ARUCO_ORIGINAL;
    case Family::ArucoMip36h12: return D::DICT_ARUCO_MIP_36h12;
    case Family::AprilTag16h5: return D::DICT_APRILTAG_16h5;
    case Family::AprilTag25h9: return D::DICT_APRILTAG_25h9;
    case Family::AprilTag36h10: return D::DICT_APRILTAG_36h10;
    case Family::AprilTag36h11: return D::DICT_APRILTAG_36h11;
    default: break;  // AprilTag 3: not an OpenCV dictionary
  }
  return D::DICT_4X4_250;  // unreachable: every enum value is handled above
}

std::vector<cv::Point2f> toContour(const std::array<cv::Point2f, 4>& q) { return {q.begin(), q.end()}; }

cv::Point2f center(const std::array<cv::Point2f, 4>& q) {
  return (q[0] + q[1] + q[2] + q[3]) * 0.25f;
}

}  // namespace

std::string_view familyName(Family family) {
  switch (family) {
    case Family::Aruco4x4: return "aruco4x4";
    case Family::Aruco5x5: return "aruco5x5";
    case Family::Aruco6x6: return "aruco6x6";
    case Family::Aruco7x7: return "aruco7x7";
    case Family::ArucoOriginal: return "arucoOriginal";
    case Family::ArucoMip36h12: return "arucoMip36h12";
    case Family::AprilTag16h5: return "apriltag16h5";
    case Family::AprilTag25h9: return "apriltag25h9";
    case Family::AprilTag36h10: return "apriltag36h10";
    case Family::AprilTag36h11: return "apriltag36h11";
    case Family::TagStandard41h12: return "tagStandard41h12";
    case Family::TagStandard52h13: return "tagStandard52h13";
    case Family::TagCircle21h7: return "tagCircle21h7";
    case Family::TagCircle49h12: return "tagCircle49h12";
    case Family::TagCustom48h12: return "tagCustom48h12";
  }
  return "unknown";
}

std::optional<Family> familyFromName(std::string_view name) {
  for (Family f : kAllFamilies) {
    if (familyName(f) == name) return f;
  }
  return std::nullopt;
}

bool isAprilTag(Family family) {
  switch (family) {
    case Family::AprilTag16h5:
    case Family::AprilTag25h9:
    case Family::AprilTag36h10:
    case Family::AprilTag36h11:
      return true;
    default:
      return false;
  }
}

bool isAprilTag3(Family family) {
  switch (family) {
    case Family::TagStandard41h12:
    case Family::TagStandard52h13:
    case Family::TagCircle21h7:
    case Family::TagCircle49h12:
    case Family::TagCustom48h12:
      return true;
    default:
      return false;
  }
}

MarkerDetector::MarkerDetector() : aprilTag3_(std::make_unique<AprilTag3Detector>()) {
  configure(DetectorConfig{});
}

MarkerDetector::~MarkerDetector() = default;

void MarkerDetector::configure(const DetectorConfig& config) {
  // The app calls configure() whenever its options object changes identity;
  // skip the (comparatively costly) rebuild when nothing actually changed, so
  // confirmation streaks are not reset needlessly.
  if (configured_ && config.families == config_.families && config.strict == config_.strict &&
      config.maxSide == config_.maxSide && config.arucoIdCount == config_.arucoIdCount &&
      config.confirmFrames == config_.confirmFrames && config.confirmMs == config_.confirmMs) {
    return;
  }
  config_ = config;
  configured_ = true;
  streaks_.clear();

  activeFamilies_.clear();
  if (config.families.empty()) {
    activeFamilies_.assign(kAllFamilies.begin(), kAllFamilies.end());
  } else {
    activeFamilies_ = config.families;
  }

  // One dictionary per OpenCV family, in opencvFamilies_ order:
  // detectMarkersMultiDict reports a dictionary index per marker, which maps
  // back to the family here. AprilTag 3 families go to the AprilTag library.
  opencvFamilies_.clear();
  for (Family f : activeFamilies_) {
    if (!isAprilTag3(f)) opencvFamilies_.push_back(f);
  }
  aprilTag3_->setFamilies(activeFamilies_);
  std::vector<cv::aruco::Dictionary> dictionaries;
  dictionaries.reserve(opencvFamilies_.size());
  for (Family f : opencvFamilies_) {
    dictionaries.push_back(cv::aruco::getPredefinedDictionary(dictionaryFor(f, config.arucoIdCount)));
  }

  cv::aruco::DetectorParameters params;
  if (config.strict) {
    // Identify mode: exact codewords only. Corner refinement is skipped: this
    // mode searches every family, so it is the slow one, and its job is to
    // find the family, not to place outlines precisely.
    params.errorCorrectionRate = 0.0;
    params.cornerRefinementMethod = cv::aruco::CORNER_REFINE_NONE;
  } else {
    // Scan mode (locked family): default error correction, refined corners.
    // The AprilTag refinement suits AprilTags only; mixed locks use subpixel.
    const bool allAprilTag =
        std::all_of(opencvFamilies_.begin(), opencvFamilies_.end(), isAprilTag);
    params.cornerRefinementMethod =
        allAprilTag ? cv::aruco::CORNER_REFINE_APRILTAG : cv::aruco::CORNER_REFINE_SUBPIX;
  }

  // Only AprilTag 3 families: OpenCV is not run (see runDetector).
  if (!dictionaries.empty()) detector_ = cv::aruco::ArucoDetector(dictionaries, params);
}

namespace geometry {

float quadArea(const std::array<cv::Point2f, 4>& q) {
  return static_cast<float>(std::abs(cv::contourArea(toContour(q))));
}

bool quadInside(const std::array<cv::Point2f, 4>& inner, const std::array<cv::Point2f, 4>& outer) {
  const auto contour = toContour(outer);
  for (const auto& p : inner) {
    // Positive inside, negative outside; allow 2 px slack for shared edges.
    if (cv::pointPolygonTest(contour, p, true) < -2.0) return false;
  }
  return true;
}

bool sameQuad(const std::array<cv::Point2f, 4>& a, const std::array<cv::Point2f, 4>& b) {
  // Two dictionaries reading the same printed square give the same or nearly
  // the same corners (corner refinement can differ slightly). Treat them as one
  // marker when their areas are within 30% and their centres within 20% of a side.
  const float areaA = quadArea(a);
  const float areaB = quadArea(b);
  if (areaA <= 0.f || areaB <= 0.f) return false;
  const float ratio = areaA / areaB;
  if (ratio < 0.7f || ratio > 1.0f / 0.7f) return false;
  const float side = std::sqrt(std::min(areaA, areaB));
  return cv::norm(center(a) - center(b)) < 0.2f * side;
}

}  // namespace geometry

void MarkerDetector::runDetector(const cv::Mat& gray, std::vector<Detection>& out) {
  out.clear();
  raw_.clear();
  if (gray.empty() || gray.type() != CV_8UC1) return;

  // Downscale large frames; detection cost grows with pixel count.
  const cv::Mat* input = &gray;
  float scaleBack = 1.0f;
  const int longSide = std::max(gray.cols, gray.rows);
  if (config_.maxSide > 0 && longSide > config_.maxSide) {
    const double s = static_cast<double>(config_.maxSide) / longSide;
    cv::resize(gray, scaled_, cv::Size(), s, s, cv::INTER_AREA);
    input = &scaled_;
    scaleBack = static_cast<float>(1.0 / s);
  }

  corners_.clear();
  ids_.clear();
  dictIndices_.clear();
  if (!opencvFamilies_.empty()) {
    detector_.detectMarkersMultiDict(*input, corners_, ids_, cv::noArray(), dictIndices_);
  }

  for (size_t i = 0; i < ids_.size(); ++i) {
    if (corners_[i].size() != 4) continue;
    // Which of our dictionaries (= families) produced this reading.
    const int dictIdx = i < dictIndices_.size() ? dictIndices_[i] : 0;
    if (dictIdx < 0 || dictIdx >= static_cast<int>(opencvFamilies_.size())) continue;
    Detection d{opencvFamilies_[dictIdx], ids_[i], {}, {}, 1, false};
    // OpenCV's AprilTag dictionaries hold the official tags (AprilRobotics
    // apriltag-imgs) rotated by 180 degrees, so on a printed official tag its
    // corner 0 is the bottom-right one. Shift by two so corner 0 is the official
    // top-left, as for ArUco (the X/Y orientation arrows depend on it).
    const int shift = isAprilTag(d.family) ? 2 : 0;
    // Back to the coordinates of the caller's (full-size) image.
    for (int c = 0; c < 4; ++c) d.corners[c] = corners_[i][(c + shift) % 4] * scaleBack;
    raw_.push_back(std::move(d));
  }

  // AprilTag 3 families, on the same (downscaled) frame.
  aprilTag3_->detect(*input, config_.strict, scaleBack, raw_);

  // 1. Drop readings that lie inside a clearly larger one: a sub-pattern of a
  //    larger marker can be a valid code of a smaller grid (a 7x7 ArUco marker
  //    yields an inner square that reads as ArUco 4x4 #649). This runs before
  //    the merge below, because such an inner square can be close enough in
  //    size to pass for the same marker. Readings of one printed square by
  //    several dictionaries share OpenCV's candidate contour, so their areas
  //    match almost exactly and none of them is dropped here.
  constexpr float kInnerAreaRatio = 0.95f;
  std::vector<float> areas(raw_.size());
  for (size_t i = 0; i < raw_.size(); ++i) areas[i] = geometry::quadArea(raw_[i].corners);
  std::vector<bool> inner(raw_.size(), false);
  for (size_t i = 0; i < raw_.size(); ++i) {
    for (size_t j = 0; j < raw_.size(); ++j) {
      if (i != j && areas[i] < kInnerAreaRatio * areas[j] &&
          geometry::quadInside(raw_[i].corners, raw_[j].corners)) {
        inner[i] = true;
        break;
      }
    }
  }

  // 2. One physical marker read by several dictionaries -> one ambiguous detection.
  for (size_t i = 0; i < raw_.size(); ++i) {
    if (inner[i]) continue;
    auto& d = raw_[i];
    auto same = std::find_if(out.begin(), out.end(),
                             [&](const Detection& o) { return geometry::sameQuad(o.corners, d.corners); });
    if (same == out.end()) {
      out.push_back(std::move(d));
    } else if (!(same->family == d.family && same->id == d.id)) {
      same->alternatives.push_back({d.family, d.id});
    }
  }
}

const std::vector<Detection>& MarkerDetector::detect(const cv::Mat& gray) {
  runDetector(gray, results_);

  // 3. Confirmation: the same reading over N consecutive processed frames,
  // spanning at least confirmMs.
  // A reading is keyed by its primary (family, id) plus its alternatives,
  // sorted, so an ambiguous marker keeps one streak regardless of which
  // candidate OpenCV happened to report first. Readings missing from this
  // frame are dropped, which restarts their streak when they come back.
  // (Two copies of the same marker in view share a key and so one streak.)
  const auto now = std::chrono::steady_clock::now();
  std::map<std::vector<FamilyId>, Streak> next;
  for (auto& d : results_) {
    std::vector<FamilyId> key{{d.family, d.id}};
    key.insert(key.end(), d.alternatives.begin(), d.alternatives.end());
    std::sort(key.begin(), key.end());
    auto prev = streaks_.find(key);
    const Streak s = prev == streaks_.end() ? Streak{1, now} : Streak{prev->second.frames + 1, prev->second.since};
    const auto heldMs = std::chrono::duration_cast<std::chrono::milliseconds>(now - s.since).count();
    d.streak = s.frames;
    d.steady = d.streak >= std::max(1, config_.confirmFrames) && heldMs >= config_.confirmMs;
    d.confirmed = d.steady && d.alternatives.empty();
    auto& slot = next[key];
    if (s.frames > slot.frames) slot = s;
  }
  streaks_ = std::move(next);
  return results_;
}

std::vector<Detection> MarkerDetector::detectOnce(const cv::Mat& gray) {
  std::vector<Detection> out;
  runDetector(gray, out);
  // A still image has no "next frame": every unambiguous reading counts.
  for (auto& d : out) {
    d.steady = true;
    d.confirmed = d.alternatives.empty();
  }
  return out;
}

}  // namespace markercheck
