# MarkerCheck — Handover Notes for Claude Code

## What we're building

A mobile app for **verifying fiducial markers installed on site**. A field worker points the phone at an installed marker; the app shows the marker's family and ID, and outlines it on screen. (A checklist of expected markers was planned but **dropped by the user on 2026-12-08**; don't add it back without asking.)

**Hard requirements**
- Detects **both ArUco and AprilTag** markers.
- **Runs fully offline** once installed (sites may have no signal). No network calls at runtime.
- **Android first, then iOS**, from **one shared codebase**.
- **Fast, real-time detection** on the live camera feed.

## Decided stack (don't change without asking)

| Layer | Choice |
|---|---|
| App framework | **Kotlin Multiplatform** + **Compose Multiplatform** (UI shared by Android and iOS) |
| Camera (Android) | **CameraX** 1.7: `LifecycleCameraController`, `PreviewView` (FILL_CENTER), `ImageAnalysis` YUV_420_888, 1280×720, KEEP_ONLY_LATEST, view-referenced analyzer coordinates |
| Storage | `KeyValueStore` (SharedPreferences on Android), JSON via kotlinx.serialization (`history.v1`, settings) |
| Detection | **One shared C++ core** (`cpp/`): **OpenCV 4.14** ArUco module (`detectMarkersMultiDict`) for ArUco + classic AprilTag, and the official **AprilTag library 3.4.5** (BSD 2-Clause, vendored in `third_party/apriltag/`) for the AprilTag 3 families |
| Platform glue | Android: JNI (`androidApp/src/main/cpp/jni_bridge.cpp`), Y plane → zero-copy `cv::Mat`, results as a flat float array (layout in `jni_bridge.cpp`, decoded in `NativeMarkerDetector.android.kt`). iOS: not linked yet (`NativeMarkerDetector.ios.kt` is a stub) |

Why: KMP runs the scan logic and UI from one Kotlin codebase, and native code gets the camera frame without copying. Keeping detection in C++ keeps it portable.

**Verify current versions** of Kotlin, Compose Multiplatform, AGP, CameraX, NDK and OpenCV against their official docs before upgrading. Don't rely on remembered version numbers.

## Architecture

```
Compose UI (shared/src/commonMain/.../ui)
   ▲ StateFlows: live (LiveFrame), mode, singleRead
ScanController (commonMain/detection)  ← Identify/Scan modes, auto-lock, probe, History, single read
   │ onFrame(detect, toView) from the CameraX analyzer thread
   ▼
NativeMarkerDetector (expect/actual) → JNI → cpp/MarkerDetector.{hpp,cpp}
   │ ALL detection logic lives in cpp/ (no platform or JNI headers)
   │ OpenCV ArucoDetector over the OpenCV families + cpp/AprilTag3.{hpp,cpp} over AprilTag 3
   ▼
{ frameWidth, frameHeight, markers: [{ family, id, corners[4], alternatives, streak, confirmed, steady }] }
   → logged as "[marker] aruco4x4#7 ..." (adb logcat | grep marker); "[perf] … fps processed · detect · frame · probe" every 2 s
```

**Rule: detection logic lives only in `cpp/`.** Kotlin decides modes, locking and History; the JNI glue only converts frames and marshals results.

## Project layout

```
markercheck/
├── androidApp/                 Android app module (MainActivity, manifest, res, signing)
│   └── src/main/cpp/           jni_bridge.cpp + CMakeLists.txt (links cpp/, AprilTag, OpenCV static: core, imgproc, objdetect)
├── shared/src/
│   ├── commonMain/.../detection   Model (families, results, options), Families (labels, grids), ScanMode (Identify/Scan
│   │                              state, auto-lock, options), ScanController, Ambiguity (probe warnings)
│   ├── commonMain/.../storage     History.kt, Settings.kt
│   ├── commonMain/.../ui          App, ScannerScreen, HistoryScreen, SettingsScreen (+ help), DictionaryPicker,
│   │                              PhotoResultScreen, Overlays, MarkerDrawing, Icons, Theme, Scrollbar
│   ├── androidMain/               CameraX preview + analyzer, photo picker, JNI detector, platform bits
│   ├── iosMain/                   stubs (camera and detector not linked yet)
│   └── commonTest/                unit tests (detection rules, live frames, storage, ambiguity)
├── iosApp/                     SwiftUI host for the shared Compose UI
├── cpp/                        MarkerDetector.{hpp,cpp}, AprilTag3.{hpp,cpp}
├── third_party/apriltag/       AprilTag 3.4.5 source (in git); third_party/opencv/android = OpenCV SDK (NOT in git)
└── tools/                      gen_markers.py, push-test-image.sh, markercam.sh, make_icon.py
```

Get the OpenCV SDK on a fresh checkout:
`curl -LO https://github.com/opencv/opencv/releases/download/4.14.0/opencv-4.14.0-android-sdk.zip`
(sha256 e8cfaf2e51f2e2127a6ede91718d1ef7587f8b6e62db922816e7c33a1f1116a7), unzip, move `OpenCV-android-sdk` to `third_party/opencv/android`.

**Family order** is shared by C++ `kAllFamilies` and Kotlin `MarkerFamily` (families cross JNI by index): append new families at the end of both.

## Marker support

- OpenCV (`getPredefinedDictionary`): ArUco `DICT_4X4_*` … `DICT_7X7_*`, `DICT_ARUCO_ORIGINAL`, `DICT_ARUCO_MIP_36h12`; classic AprilTag `16h5`, `25h9`, `36h10`, `36h11`. Scan mode refines corners with subpixel, never `CORNER_REFINE_APRILTAG` (it runs its own quad search and took ~45 ms per frame on the phone).
- **OpenCV's AprilTag dictionaries are the official tags rotated 180°.** Their corners are shifted by two in `MarkerDetector.cpp`, so corner 0 is the official top-left (the X/Y arrows depend on it); `tools/gen_markers.py` draws them the official way up.
- **AprilTag 3** (`tagStandard41h12`, `tagStandard52h13`, `tagCircle21h7`, `tagCircle49h12`, `tagCustom48h12`) go through the AprilTag library (added 2026-12-12), on the same downscaled gray frame (wrapped as `image_u8_t`, no copy; the library only reads it with `quad_sigma` 0).
  - Their readings join OpenCV's before the inner-quad drop and same-quad merge, so ambiguity and confirmation work the same.
  - Corners: the library finds the inner border (`width_at_border`); `AprilTag3.cpp` projects tag coordinates ±`total_width/width_at_border` through `det->H`, so outlines wrap the printed tag, top-left first, clockwise (checked against official images, also rotated).
  - Decode tables are 16 bytes × 3 × codes × (1 + nbits) per corrected bit: 52h13/49h12/48h12 match exactly (2–3 MB; 1 bit would be 100–160 MB each), 41h12 and 21h7 correct 1 bit (strict = hamming 0). Families are created once and shared by all detector instances (detach before `apriltag_detector_destroy`, it frees family tables). The first Identify frame builds them (~100 ms on the emulator).
  - Test images: `tools/gen_markers.py` renders them from the vendored code tables (matches the official apriltag-imgs PNGs cell for cell).

## Auto-detecting the marker family (required feature)

The user doesn't want to pre-select the dictionary.

1. **Identify mode**: all families, **exact codes only** (error correction 0). A reading is confirmed after the **same family + ID for 5 frames and at least 1 s** (`IDENTIFY_CONFIRM_FRAMES`, `CONFIRM_MS`). A marker that decodes in more than one family is **ambiguous**; never guess.
2. **Scan mode** (locked): only the locked families, OpenCV's default error correction, 2 frames + 1 s. Can lock to **several families**. If locked families share a grid (e.g. ArUco 6×6 + AprilTag 36h11), Scan mode keeps exact matching so error correction can't turn one family's marker into another's code.

Known limits (shown in the UI and docs):
- Size variants of one ArUco grid can't be told apart (`DICT_4X4_50` ID 7 == `DICT_4X4_1000` ID 7): one family, "ArUco 4×4 · ID 7".
- Same-grid families can collide: 4×4 (ArUco 4×4, AprilTag 16h5); 5×5 (ArUco 5×5, Original, AprilTag 25h9); 6×6 (ArUco 6×6, MIP 36h12, AprilTag 36h10, 36h11). The only exact cross-family collisions found: AprilTag 16h5 #16 = ArUco 4×4 #227, 16h5 #18 = 4×4 #854 (test marker for ambiguity: 16h5 #16).

Details (`ScanMode.kt`, `ScanController.kt`, `cpp/MarkerDetector.cpp`):
- Auto-lock takes every family confirmed in view, but waits until no clear reading is still confirming (ambiguous ones don't block or vote).
- **Background Identify pass ("probe")**: a second detector runs strict all-family detection on every 6th processed frame (`PROBE_EVERY`; auto-lock only, or in Manual for the auto ID range); a family it confirms (5 probe passes) is added to the lock. Logged as `[marker] probe: ...`.
- **Ambiguity warnings while locked** (`Ambiguity.kt`): the locked search can't see that a marker is also another family's code; the probe can. Its ambiguous readings are held for 1.5 s and merged into each frame (a matching main reading becomes ambiguous), so the user sees an orange warning instead of nothing. Ambiguous markers count as read once steady (main detector: frames + 1 s; probe: 2 passes and 1 s) and go to History with every candidate.
- **ArUco ID range**: Auto (default) or fixed 50/100/250/1000. Auto: Identify and the probe search 0–999; the lock takes the smallest standard range covering the confirmed ArUco NxN IDs (min 0–49), and the probe widens it when it confirms a higher ID (never narrows). A too-small range is safe with OpenCV's error correction (rate 0.6): IDs outside 0–49 are ≥2/5/9/15 bits (4×4/5×5/6×6/7×7) from any inside, more than the 0/1/3/5 bits corrected (checked 2026-12-08).
- Confirmation lives in C++: per-reading streaks keyed by family + ID + alternatives; `steady` = frames and `confirmMs` reached, `confirmed` = steady and not ambiguous. Photos (`detectOnce`): every unambiguous reading is confirmed.

## UI (layout modelled on the QRieux scanner screenshot the user shared; no Create tab, no guide frame)

- Full-screen camera; top row: round gallery button (left; **long-press = debug test image**, debug builds), family pill (centre, opens the Marker Families picker), flash (right, only with a torch). Below the flash: the **single read** toggle.
- Bottom tabs Scan / History / Settings (Help lives inside Settings, user's choice 2026-12-08). The scanner keeps its lock off-tab; the camera stops.
- **Single read** (2026-12-12): stops at the readable marker closest to the frame centre, freezes the frame (`PreviewView.getBitmap()`, view-sized so outlines line up) and shows a card with Scan again. An ambiguous read lists every family it can be. After Scan again the same marker is ignored until it has been out of view for 1 s. Back = Scan again.
- Overlay colours: **green** confirmed, **yellow** confirming ("ArUco 4×4 · ID 7 …"), **orange** ambiguous. Yellow flicker of a false reading is expected and fine (user, 2026-12-12): only green counts.
- History: one entry per family + ID; an ambiguous marker gets its own entry with every candidate (shown orange, `alternatives` in the stored JSON, only written for ambiguous entries). Camera re-sightings count after 3 s out of view. Gallery photos: all families, strict, full resolution (≤2000 px).
- Family picker: **Auto | Manual**. Auto shows the lock + Re-identify; Manual has family checkboxes (ArUco group holds the ID range). Switching to Manual starts from the auto-locked families.
- Settings: Theme System/Light/Dark (camera screen, picker and photo result stay dark); **Show orientation** (off by default) draws X (centre → right-edge midpoint, red) and Y (centre → bottom-edge midpoint, blue, image convention) arrows from the 4 corners. The user chose this flat drawing over 3D pose (no lens data); corner-0 marking was tried and dropped at their request.
- Photo result: image, then a divider and a "Results" header with the count, scrollable list with a scroll bar.
- Scroll bars (`Scrollbar.kt`, History, Settings, picker, photo results) show while scrolling and fade out 1 s after, like native Android (user, 2026-12-12).
- No hint text over the camera (it flickered). Velocity prediction of outlines was tried and **removed at the user's request**; don't re-add without asking.
- App icon = the Scan tab glyph (`Icons.kt` "marker"), white on slate; keep the two in sync. `tools/make_icon.py` (Pillow) writes the launcher icons into `androidApp/src/main/res`.
- Wording: the user dislikes ";" and ":" in UI prose. Help mentions no "site" in the family-finding card and no QR readers.

## Known detection pitfalls (found in testing)

- **False positives from dense dictionaries.** `4X4_1000` covers ~6% of all 4×4 bit patterns, so textured scenes give exact-code false hits even in strict mode (e.g. `aruco4x4#896` on a TV; phone: #428, #657, #944, #190 in the probe). Hence the small auto ID range and the 1 s confirm time.
- **ArUco Original #1023** (phone, 2026-12-12) = white rectangle in a black frame; screens and frames match it exactly, even strict (Original gets no error correction: maxCorrectionBits 1 × 0.6 = 0). At ~8 fps, 2 frames let it lock and enter History. Fixed with `CONFIRM_MS`; the user **rejected filtering such IDs**.
- **Marker-inside-marker.** A 7×7 ArUco marker also yields `aruco4x4#649` from an inner square ~3% inside its border. A reading inside a reading with ≥5% more area is dropped *before* same-quad merging. Real cross-family readings of one square share OpenCV's candidate contour, so their areas match.
- Same-quad readings are merged into one detection with `alternatives` (= ambiguous, never confirmed). An old bug (fixed 2026-12-09) emptied `alternatives` with a self-move.
- Verified on the emulator (2026-12-12, debug test image `tools/markers/sheet_all.png`): all 15 families decode to the right family + ID, no cross-family mix-ups; AprilTag 3 outlines wrap the printed tag.

## Performance

- Detection runs on the CameraX analyzer thread on the Y plane, downscaled to 640 px (`MAX_SIDE`), detector objects and buffers reused.
- The probe runs fully async on its own thread (`BackgroundWorker`), on a copy of the Y plane (`GrayFrameCopy`), one pass at a time; its options are applied on that thread and a result from old options is dropped. The main detector never waits for it.
- Phone (Galaxy A55, 2026-12-12, locked to AprilTag 25h9): ~15 fps with detect ~55 ms, then ~30 fps (camera limit) with detect ~11–13 ms after dropping `CORNER_REFINE_APRILTAG` and making the probe async. The probe (all families) takes 40–70 ms.
- Tried and not kept (2026-12-12): ArUco Nano (reads only MIP 36h12 and AprilTag 36h11, one marker per ID); a single adaptive-threshold window (~3 ms gain, risks very small or large markers); classic AprilTag through the AprilTag library (~21 ms vs ~10 ms with OpenCV, less error correction, no 36h10).
- Emulator: Identify with all 15 families ~14 ms per frame.

## Phases

| # | Phase | Status |
|---|---|---|
| 0–3 | Environment, camera, C++ detector, overlay + family handling | Done |
| 4 | ~~Checklist~~ | **Dropped** (user decision, 2026-12-08) |
| 5 | Field test + tuning | Ongoing on the user's phone |
| 6 | iOS | Same app on iPhone: OpenCV xcframework, C header over `cpp/` for cinterop, CVPixelBuffer luminance plane, signing |
| 7 | Official AprilTag lib | Done 2026-12-12 |

## Working conventions

- Kotlin official style. C++20 (`cpp/` stays free of platform headers).
- Test on a **real device** when you can; the emulator with the virtual webcam is the stand-in.
- When a native build fails: run the build, read the full error, fix, rebuild. Don't guess.
- Never add runtime network calls (offline requirement). The release manifest has CAMERA only.
- Keep OpenCV SDK binaries out of git.
- Don't commit unless the user asks; confirm before pushing or publishing.

## Commands

```bash
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
./gradlew :shared:testAndroidHostTest                              # unit tests
./gradlew :androidApp:assembleDebug                                # debug APK (arm64 + x86_64) → androidApp/build/outputs/apk/debug/
./gradlew :androidApp:assembleDebug -Pmarkercheck.abis=arm64-v8a  # phone only, faster
./gradlew :androidApp:assembleRelease -Pmarkercheck.abis=arm64-v8a # release APK, signed with the release key (below)
adb install -r androidApp/build/outputs/apk/debug/androidApp-debug.apk   # with phone + emulator attached: ANDROID_SERIAL=...
adb logcat | grep -i marker                                        # detector logs

# Test markers and images
uv run --no-project --with opencv-python-headless python tools/gen_markers.py   # → tools/markers/ (gitignored), incl. sheet_all.png
tools/push-test-image.sh tools/markers/sheet_all.png   # then LONG-PRESS the gallery button (debug builds)
tools/markercam.sh tools/markers/apriltag36h11_3.png   # live camera via virtual webcam (see Environment)
emulator -avd Medium_Phone_API_37.0 -no-snapshot -camera-back webcam1
```

Debug builds are `com.markercheck.debug` ("MarkerCheck debug") and install next to the release app.

## Releases

- APK on GitHub Releases (github.com/agtbaskara/markercheck), no Play Store. Asset `MarkerCheck-<version>.apk`; notes from `CHANGELOG.md`; tag `v<version>`.
- Bump `versionCode` (+1) and `versionName` in `androidApp/build.gradle.kts` for each release.
- Release signing key: `~/lab/keystores/markercheck-release.jks` (outside the repo; alias `markercheck`, CN=MarkerCheck, SHA-256 6415efb3…b3c9), passwords in `~/.gradle/gradle.properties` as `MARKERCHECK_RELEASE_*`. Never commit or print them. Without them `assembleRelease` falls back to the debug key. Every update must use this key, or users have to uninstall first.

## Environment (Linux dev machine, Ubuntu 26.04)

- Kotlin 2.5.0, Compose Multiplatform 1.13.0, AGP 9.5.3, Gradle 9.7.1, CameraX 1.7.0 (`gradle/libs.versions.toml`).
- JDK 17 for Gradle: `JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64` (system `java` is 25; leave it).
- `ANDROID_HOME=~/Android/Sdk`; compileSdk 37, targetSdk 36, minSdk 24, **NDK 27.1.12297006**, CMake 3.22.1.
- OpenCV 4.14.0 Android SDK in `third_party/opencv/android` (from GitHub releases; opencv.org blocks automated fetches). OpenCV 5.x exists but 4.x is pinned.
- Phone: Samsung Galaxy A55 (`RRCX60446WN`) over USB debugging. Emulator AVD `Medium_Phone_API_37.0` (x86_64, Android 17).
- **Virtual webcam for the emulator**: v4l2loopback device `MarkerCam` = `/dev/video2` (must follow video0/1 with no gap). The user loads it (`sudo modprobe v4l2loopback video_nr=2 card_label=MarkerCam exclusive_caps=1`; again after each reboot). `tools/markercam.sh <marker.png>` (ffmpeg) must run before the emulator starts; killing it breaks the emulator camera until the emulator restarts. The emulator shows only a zoomed part of the webcam image, so the script tiles the marker 4×2.
- The default emulator back camera (`virtualscene`) is a 3D room; use the virtual webcam or the debug test image instead.

## Open questions (ask the user)

1. Which marker families are installed on site? (Auto-detect covers it, but useful for defaults and testing.)
2. Any need for distance/pose estimation, or IDs only? (Pose needs camera calibration; out of scope unless asked.)
3. Typical marker size and viewing distance on site (affects resolution tuning).

## Background decisions

- Considered: Capacitor + OpenCV.js (WebAssembly is slower), Flutter + OpenCV via FFI (camera plugin copies frames), .NET MAUI, Qt, Unity, fully native.
- Existing iOS "AprilTag" app (Edwin Olson) reads AprilTag only, no ArUco, which is why we're building our own.
