# Changelog

## 1.1.0 (2026-12-12)

- Faster scanning: about twice the frame rate when locked to AprilTag
  families (about 15 to 30 fps on a Galaxy A55). The background pass that
  looks for other families no longer slows the camera down.

## 1.0.0 (2026-12-12)

First release (Android, arm64, Android 7.0+).

- Live scanning of ArUco (4×4, 5×5, 6×6, 7×7, Original, MIP 36h12),
  AprilTag (16h5, 25h9, 36h10, 36h11) and AprilTag 3 (Standard 41h12,
  Standard 52h13, Circle 21h7, Circle 49h12, Custom 48h12) markers, with
  outline, family and ID.
- Auto mode finds the marker family by itself (exact codes held for about a
  second, then locks; a background pass adds other families seen later).
  Manual mode to tick families; ArUco ID range Auto or fixed.
- Ambiguous markers (a code valid in several families) are shown with every
  family they can be, never guessed, and saved that way in History.
- Single read mode: stops at the marker in the centre and shows it, with
  Scan again.
- Read markers from a gallery photo.
- History of markers read, stored on the phone only.
- Settings: light/dark theme, X/Y orientation arrows, help.
- Fully offline: the only permission is the camera.
