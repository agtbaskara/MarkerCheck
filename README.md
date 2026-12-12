# MarkerCheck

An Android app for checking fiducial markers installed on site. Point the phone
at a marker: MarkerCheck outlines it and shows its family and ID. It reads
**ArUco** and **AprilTag** markers, works out the family by itself, and runs
**fully offline** (the only permission is the camera).

Also reads markers from gallery photos and keeps a History of every marker
read, stored on the phone only.

<p align="center">
  <img src="docs/screenshots/1_scanner.png" width="250" alt="Scanner: ArUco, AprilTag and AprilTag 3 markers outlined live, with their X and Y axes">
  <img src="docs/screenshots/2_photo.png" width="250" alt="Photo result: all fifteen supported families">
  <img src="docs/screenshots/3_history.png" width="250" alt="History of markers read">
</p>

## Install

Download `MarkerCheck-<version>.apk` from [Releases](../../releases) on the
phone, open it, and allow installing when Android asks.
Needs Android 7.0+ on a 64-bit (arm64) phone.

## Using the app

- **Marker Families** button (top centre): **Auto** finds and locks the families by
  itself; **Manual** lets you tick them. Also sets the ArUco ID range (Auto
  by default: follows the highest ID seen).
- **Gallery** (top left): read a photo. **Flash** (top right): torch on/off.
- **Single read** (button on the right, below the flash): stops at the marker
  in the centre and shows it, with **Scan again** for the next one. Tap again
  to go back to reading every marker in view.
- **Settings** tab: light/dark theme, and **Show orientation** (draws each
  marker's X and Y axes). Help is there too.
- Outlines: **green** = confirmed, **yellow** = confirming (hold steady),
  **orange** = ambiguous (code fits several families; tick the right one in
  Manual). Ambiguous markers are saved in History with every family they
  can be.

## Supported markers

| System | Families |
|---|---|
| ArUco | 4×4, 5×5, 6×6, 7×7 (IDs up to 0–999), Original, MIP 36h12 |
| AprilTag | 16h5, 25h9, 36h10, 36h11 |
| AprilTag 3 | Standard 41h12, Standard 52h13, Circle 21h7, Circle 49h12, Custom 48h12 |

Limits: ArUco size variants (`4X4_50` vs `4X4_1000`) can't be told apart and
show as one family; same-grid families can share codes, so such markers are
shown as ambiguous rather than guessed; Standard 52h13, Circle 49h12 and
Custom 48h12 are read without error correction (its tables would take over
100 MB each), so damaged or blurry tags of those may not read.

## How it works

The app is Kotlin Multiplatform with a Compose Multiplatform UI. On Android,
CameraX hands each frame to a shared C++ detector (`cpp/`) through JNI, which
reads the grayscale plane without copying. The detector uses OpenCV 4.14's
ArUco module for ArUco and classic AprilTag, and the official AprilTag library
for the AprilTag 3 families. Kotlin code decides the scan mode, the locked
families and what goes to History.

Auto mode first searches every family with exact codes only, and locks once a
marker reads the same way for about a second (5 frames and 1 s). Locked, it
searches only those families with error correction (faster, copes with blur),
while a background pass on every 6th frame adds any other family that appears
and warns about markers that fit more than one family.

## Building

Needs JDK 17 and the Android SDK with NDK 27.1 and CMake 3.22.

```bash
# OpenCV Android SDK (not in git)
curl -LO https://github.com/opencv/opencv/releases/download/4.14.0/opencv-4.14.0-android-sdk.zip
unzip opencv-4.14.0-android-sdk.zip
mkdir -p third_party/opencv && mv OpenCV-android-sdk third_party/opencv/android

./gradlew :shared:testAndroidHostTest      # unit tests
./gradlew :androidApp:assembleDebug        # debug APK (installs as "MarkerCheck debug")

# Release APK → androidApp/build/outputs/apk/release/androidApp-release.apk
./gradlew :androidApp:assembleRelease -Pmarkercheck.abis=arm64-v8a
```

Release builds are signed with the key set as `MARKERCHECK_RELEASE_STORE_FILE`,
`_KEY_ALIAS`, `_STORE_PASSWORD` and `_KEY_PASSWORD` in
`~/.gradle/gradle.properties` (never commit these); without them the debug key
is used. Design notes, test tools and emulator setup are in `CLAUDE.md`.

## License

Apache License 2.0, see [LICENSE](LICENSE) and [NOTICE](NOTICE). Uses OpenCV,
Kotlin, Compose Multiplatform, AndroidX/CameraX and Material Symbols icons
(Apache 2.0), and the AprilTag library (BSD 2-Clause).

## Credits

UI layout inspired by [QRieux](https://github.com/abumalick/QRieux).
