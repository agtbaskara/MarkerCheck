cmake_minimum_required(VERSION 3.22.1)
project(markercheck C CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Repo root (passed from build.gradle.kts). The shared detector lives in ${MARKERCHECK_ROOT}/cpp.
if (NOT DEFINED MARKERCHECK_ROOT)
  get_filename_component(MARKERCHECK_ROOT "${CMAKE_SOURCE_DIR}/../../../.." ABSOLUTE)
endif()
set(OPENCV_ANDROID_SDK "${MARKERCHECK_ROOT}/third_party/opencv/android")

# Official AprilTag library (BSD 2-Clause, vendored source) for the AprilTag 3
# families: only the detector, its common helpers and those five families.
set(APRILTAG_DIR "${MARKERCHECK_ROOT}/third_party/apriltag")
file(GLOB APRILTAG_COMMON_SRC "${APRILTAG_DIR}/common/*.c")
add_library(apriltag STATIC
  ${APRILTAG_DIR}/apriltag.c
  ${APRILTAG_DIR}/apriltag_quad_thresh.c
  ${APRILTAG_DIR}/tagStandard41h12.c
  ${APRILTAG_DIR}/tagStandard52h13.c
  ${APRILTAG_DIR}/tagCircle21h7.c
  ${APRILTAG_DIR}/tagCircle49h12.c
  ${APRILTAG_DIR}/tagCustom48h12.c
  ${APRILTAG_COMMON_SRC}
)
target_include_directories(apriltag PUBLIC ${APRILTAG_DIR})
set_target_properties(apriltag PROPERTIES C_STANDARD 99 POSITION_INDEPENDENT_CODE ON)
# Upstream builds with -O3 in Release; keep it fast in debug builds too.
target_compile_options(apriltag PRIVATE -O3 -w)

add_library(markercheck SHARED
  jni_bridge.cpp
  ${MARKERCHECK_ROOT}/cpp/MarkerDetector.cpp
  ${MARKERCHECK_ROOT}/cpp/AprilTag3.cpp
)
target_include_directories(markercheck PRIVATE ${MARKERCHECK_ROOT}/cpp)

# OpenCV Android SDK (not in git; see README). Linked statically and only the
# modules the detector uses, so the APK does not carry libopencv_java4.so.
set(OpenCV_STATIC ON)
set(OpenCV_DIR "${OPENCV_ANDROID_SDK}/sdk/native/jni")
if (NOT EXISTS "${OpenCV_DIR}/OpenCVConfig.cmake")
  message(FATAL_ERROR "OpenCV Android SDK not found at ${OPENCV_ANDROID_SDK}. "
                      "Download opencv-4.14.0-android-sdk.zip and unpack OpenCV-android-sdk there.")
endif()
find_package(OpenCV REQUIRED COMPONENTS core imgproc objdetect)

find_library(LOG_LIB log)
find_library(JNIGRAPHICS_LIB jnigraphics)

target_link_libraries(markercheck PRIVATE apriltag ${OpenCV_LIBS} ${LOG_LIB} ${JNIGRAPHICS_LIB})
# 16 KB page size support (required for new apps on Android 15+ devices).
target_link_options(markercheck PRIVATE "-Wl,-z,max-page-size=16384")
