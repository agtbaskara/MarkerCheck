#pragma once

// AprilTag 3 families (tagStandard41h12, tagStandard52h13, tagCircle21h7,
// tagCircle49h12, tagCustom48h12), which OpenCV's ArUco module cannot read,
// through the official AprilTag C library (third_party/apriltag, BSD 2-Clause).
// The library's types stay inside AprilTag3.cpp.

#include <memory>
#include <vector>

#include <opencv2/core.hpp>

#include "MarkerDetector.hpp"

namespace markercheck {

class AprilTag3Detector {
 public:
  AprilTag3Detector();
  ~AprilTag3Detector();
  AprilTag3Detector(const AprilTag3Detector&) = delete;
  AprilTag3Detector& operator=(const AprilTag3Detector&) = delete;

  // Families to search (AprilTag 3 ones only; others are ignored).
  void setFamilies(const std::vector<Family>& families);
  bool empty() const { return families_.empty(); }

  // Appends readings in `gray` (read only, any row stride) to `out`, corners
  // multiplied by `scaleBack`. The corners are the printed tag's outer edge,
  // clockwise from its top-left (as for ArUco), not the inner border the
  // library locates. strict: exact codes only.
  void detect(const cv::Mat& gray, bool strict, float scaleBack, std::vector<Detection>& out);

 private:
  struct Impl;
  std::unique_ptr<Impl> impl_;
  std::vector<Family> families_;
};

}  // namespace markercheck
