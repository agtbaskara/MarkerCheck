// MarkerCheck detection core.
//
// All marker detection logic lives here. This file must stay free of platform
// headers (no Android, iOS or JNI includes): platform glue
// converts a camera frame into a grayscale cv::Mat and calls detect().
#pragma once

#include <array>
#include <chrono>
#include <cstdint>
#include <map>
#include <memory>
#include <optional>
#include <string_view>
#include <utility>
#include <vector>

#include <opencv2/core.hpp>
#include <opencv2/objdetect/aruco_detector.hpp>

namespace markercheck {

// Marker families: the ones OpenCV's ArUco module can read, then the
// AprilTag 3 ones, read by the official AprilTag library (AprilTag3.hpp).
//
// ArUco size variants (e.g. DICT_4X4_50 vs DICT_4X4_1000) share codewords for
// the same ID, so they cannot be told apart from an image. Each grid is
// therefore one family; DetectorConfig::arucoIdCount picks how many IDs of it
// are searched.
enum class Family {
  Aruco4x4,       // DICT_4X4_{50,100,250,1000}
  Aruco5x5,       // DICT_5X5_*
  Aruco6x6,       // DICT_6X6_*
  Aruco7x7,       // DICT_7X7_*
  ArucoOriginal,  // DICT_ARUCO_ORIGINAL (5x5 grid, 1024 IDs)
  ArucoMip36h12,  // DICT_ARUCO_MIP_36h12 (6x6 grid, 250 IDs)
  AprilTag16h5,   // DICT_APRILTAG_16h5 (4x4 grid)
  AprilTag25h9,   // DICT_APRILTAG_25h9 (5x5 grid)
  AprilTag36h10,  // DICT_APRILTAG_36h10 (6x6 grid)
  AprilTag36h11,  // DICT_APRILTAG_36h11 (6x6 grid)
  TagStandard41h12,  // AprilTag 3 (AprilTag library from here on)
  TagStandard52h13,
  TagCircle21h7,
  TagCircle49h12,
  TagCustom48h12,
};

// Order = the app's MarkerFamily enum (families cross the JNI bridge by index).
inline constexpr std::array<Family, 15> kAllFamilies = {
    Family::Aruco4x4,         Family::Aruco5x5,         Family::Aruco6x6,
    Family::Aruco7x7,         Family::ArucoOriginal,    Family::ArucoMip36h12,
    Family::AprilTag16h5,     Family::AprilTag25h9,     Family::AprilTag36h10,
    Family::AprilTag36h11,    Family::TagStandard41h12, Family::TagStandard52h13,
    Family::TagCircle21h7,    Family::TagCircle49h12,   Family::TagCustom48h12,
};

// Stable machine name, e.g. "aruco4x4", "apriltag36h11".
std::string_view familyName(Family family);
std::optional<Family> familyFromName(std::string_view name);
// Classic AprilTag families, read through OpenCV.
bool isAprilTag(Family family);
// AprilTag 3 families, read through the AprilTag library.
bool isAprilTag3(Family family);

class AprilTag3Detector;

struct FamilyId {
  Family family;
  int id;
  bool operator==(const FamilyId& o) const { return family == o.family && id == o.id; }
  bool operator<(const FamilyId& o) const {
    return family != o.family ? family < o.family : id < o.id;
  }
};

struct Detection {
  Family family;
  int id;
  // Corners in the coordinates of the image passed to detect(), clockwise
  // starting at the marker's top-left corner.
  std::array<cv::Point2f, 4> corners;
  // Other (family, id) readings of the same physical marker in this frame.
  // Non-empty means the marker is ambiguous: do not pick a family from it.
  std::vector<FamilyId> alternatives;
  // Consecutive processed frames in which this exact reading (incl. its
  // alternatives) was seen, including this one.
  int streak = 1;
  // Seen steadily: streak >= confirmFrames and in view (every processed frame)
  // for at least confirmMs. Set for ambiguous readings too.
  bool steady = false;
  // Steady and not ambiguous.
  bool confirmed = false;
};

struct DetectorConfig {
  // Families to search. Empty means all families.
  std::vector<Family> families;
  // Identify mode: accept only exact codewords (no bit error correction) so a
  // marker from one family is not mis-read as a near codeword of another.
  // Scan mode (false): default error correction, refined corners.
  bool strict = true;
  // Images whose longer side exceeds this are downscaled before detection.
  // 0 disables downscaling.
  int maxSide = 640;
  // ArUco NxN grids: search IDs 0..arucoIdCount-1 (50, 100, 250 or 1000).
  // Fewer IDs = far fewer false positives on textured scenes.
  int arucoIdCount = 250;
  // Frames a reading must persist before it is confirmed.
  int confirmFrames = 5;
  // ...and must also stay in view this long (ms), so a short flicker of a
  // false reading is not confirmed however fast the phone processes frames.
  int confirmMs = 0;
};

class MarkerDetector {
 public:
  MarkerDetector();
  ~MarkerDetector();
  MarkerDetector(const MarkerDetector&) = delete;
  MarkerDetector& operator=(const MarkerDetector&) = delete;

  // Rebuilds the OpenCV detector. Cheap to call with an unchanged config.
  // Resets confirmation streaks when the config changes.
  void configure(const DetectorConfig& config);
  const DetectorConfig& config() const { return config_; }

  // Detects markers in an 8-bit single-channel image. `gray` may be a view
  // over camera memory with a row stride (it is never written to).
  // Returned corners are in `gray`'s coordinates. The reference stays valid
  // until the next call. Updates streaks: call once per processed frame.
  const std::vector<Detection>& detect(const cv::Mat& gray);

  // Detects without touching streaks (e.g. for a one-off still image).
  std::vector<Detection> detectOnce(const cv::Mat& gray);

 private:
  void runDetector(const cv::Mat& gray, std::vector<Detection>& out);

  DetectorConfig config_;
  bool configured_ = false;
  std::vector<Family> activeFamilies_;
  // activeFamilies_ split by library. OpenCV's dictionary index = position here.
  std::vector<Family> opencvFamilies_;
  cv::aruco::ArucoDetector detector_;
  std::unique_ptr<AprilTag3Detector> aprilTag3_;

  // Streak of each reading (primary + alternatives) seen in the previous frame.
  struct Streak {
    int frames = 0;
    std::chrono::steady_clock::time_point since;
  };
  std::map<std::vector<FamilyId>, Streak> streaks_;

  // Reused per-frame buffers (no per-frame allocation once sizes settle).
  cv::Mat scaled_;
  std::vector<std::vector<cv::Point2f>> corners_;
  std::vector<int> ids_;
  std::vector<int> dictIndices_;
  std::vector<Detection> raw_;
  std::vector<Detection> results_;
};

// Exposed for tests.
namespace geometry {
// True if every corner of `inner` lies inside `outer` (with a small margin).
bool quadInside(const std::array<cv::Point2f, 4>& inner, const std::array<cv::Point2f, 4>& outer);
// True if both quads cover (almost) the same area: same physical marker.
bool sameQuad(const std::array<cv::Point2f, 4>& a, const std::array<cv::Point2f, 4>& b);
float quadArea(const std::array<cv::Point2f, 4>& q);
}  // namespace geometry

}  // namespace markercheck
