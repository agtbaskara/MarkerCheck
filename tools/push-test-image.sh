#!/usr/bin/env bash
# Copy an image into the debug app's private files dir as the "test image".
# Usage: tools/push-test-image.sh path/to/marker.png
# Then long-press the gallery button in the app (debug builds only).
set -euo pipefail
img="${1:?usage: $0 path/to/image.(png|jpg)}"
pkg=com.markercheck.debug  # debug builds only (they have the test-image shortcut)
adb push "$img" /data/local/tmp/markercheck-test-image >/dev/null
adb shell run-as "$pkg" mkdir -p files
adb shell run-as "$pkg" cp /data/local/tmp/markercheck-test-image files/test.jpg
adb shell rm /data/local/tmp/markercheck-test-image
echo "Pushed $img -> /data/user/0/$pkg/files/test.jpg. Long-press the gallery button in the app."
