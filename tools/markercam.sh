#!/usr/bin/env bash
# Stream a marker image into the v4l2loopback virtual webcam ("MarkerCam") so the
# Android emulator's back camera sees it. Runs until Ctrl-C.
#
# One-time setup (needs sudo; Secure Boot: enroll the MOK key on reboot):
#   sudo apt install v4l2loopback-dkms v4l2loopback-utils
#   sudo modprobe v4l2loopback video_nr=2 card_label=MarkerCam exclusive_caps=1
# The device number must follow the existing /dev/video* with no gap, or the
# emulator will not find it at startup. Then start the emulator with:
#   emulator -avd Medium_Phone_API_37.0 -no-snapshot -camera-back webcam1
# (`emulator -webcam-list` shows the right webcamN; this script must be running.)
#
# The emulator only passes a zoomed part of the webcam image to the camera, so
# the marker is tiled 4x2 across the frame: any crop still contains a marker.
#
# Usage: tools/markercam.sh [marker.png] [/dev/videoN]
set -euo pipefail
img="${1:-$(dirname "$0")/markers/aruco4x4_7.png}"
dev="${2:-/dev/video2}"
exec ffmpeg -nostdin -loglevel warning -re -loop 1 -framerate 240 -i "$img" \
  -vf "crop=600:600:0:0,scale=300:300,pad=320:360:10:30:white,tile=4x2,format=yuv420p" \
  -r 30 -f v4l2 "$dev"
