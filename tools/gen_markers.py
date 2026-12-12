"""Generate test marker images (PNG) for MarkerCheck.

Usage (needs OpenCV for Python; uv fetches it on the fly):
    uv run --no-project --with opencv-python-headless python tools/gen_markers.py [out_dir]

Writes one PNG per marker (white quiet zone + label) and a sheet with all of
them. Use them as emulator posters:
    emulator -avd <avd> -camera-back virtualscene -virtualscene-poster wall=/abs/path/<file>.png
or print them for real-device tests.

AprilTag 3 families (not in OpenCV) are drawn from the code tables of the
vendored AprilTag library (third_party/apriltag/tag*.c), the same way as the
official images (AprilRobotics apriltag-imgs).
"""

import os
import re
import sys

import cv2
import numpy as np

# (family name used by the app, OpenCV dictionary, marker id)
MARKERS = [
    ("aruco4x4", cv2.aruco.DICT_4X4_1000, 7),
    ("aruco5x5", cv2.aruco.DICT_5X5_1000, 42),
    ("aruco6x6", cv2.aruco.DICT_6X6_1000, 23),
    ("aruco7x7", cv2.aruco.DICT_7X7_1000, 5),
    ("arucoOriginal", cv2.aruco.DICT_ARUCO_ORIGINAL, 11),
    ("arucoMip36h12", cv2.aruco.DICT_ARUCO_MIP_36h12, 9),
    ("apriltag16h5", cv2.aruco.DICT_APRILTAG_16h5, 4),
    ("apriltag25h9", cv2.aruco.DICT_APRILTAG_25h9, 8),
    ("apriltag36h10", cv2.aruco.DICT_APRILTAG_36h10, 12),
    ("apriltag36h11", cv2.aruco.DICT_APRILTAG_36h11, 3),
]

# (family name used by the app = AprilTag library family name, marker id)
APRILTAG3_MARKERS = [
    ("tagStandard41h12", 7),
    ("tagStandard52h13", 21),
    ("tagCircle21h7", 5),
    ("tagCircle49h12", 33),
    ("tagCustom48h12", 14),
]

APRILTAG_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "third_party", "apriltag")

MARKER_PX = 400
MARGIN_PX = 100
LABEL_PX = 60


def render(family: str, dict_id: int, marker_id: int) -> np.ndarray:
    dictionary = cv2.aruco.getPredefinedDictionary(dict_id)
    marker = cv2.aruco.generateImageMarker(dictionary, marker_id, MARKER_PX)
    if family.startswith("apriltag"):
        # OpenCV draws AprilTags rotated 180 degrees from the official images
        # (AprilRobotics apriltag-imgs); draw them the official way up.
        marker = np.rot90(marker, 2)
    size = MARKER_PX + 2 * MARGIN_PX
    img = np.full((size + LABEL_PX, size), 255, np.uint8)
    img[MARGIN_PX : MARGIN_PX + MARKER_PX, MARGIN_PX : MARGIN_PX + MARKER_PX] = marker
    cv2.putText(img, f"{family} #{marker_id}", (MARGIN_PX, size + 20),
                cv2.FONT_HERSHEY_SIMPLEX, 1.0, 0, 2, cv2.LINE_AA)
    return img


def apriltag3_cells(family: str, marker_id: int) -> np.ndarray:
    """Tag cells (0 black, 255 white, 128 = not part of the tag), official orientation."""
    src = open(os.path.join(APRILTAG_DIR, f"{family}.c")).read()

    def num(field: str) -> int:
        return int(re.search(rf"tf->{field} = (\w+);", src).group(1))

    nbits, total, border = num("nbits"), num("total_width"), num("width_at_border")
    reversed_border = re.search(r"tf->reversed_border = (\w+);", src).group(1) == "true"
    table = re.search(r"codedata\[\d+\] = \{(.*?)\};", src, re.S).group(1)
    code = int(re.findall(r"0x([0-9a-fA-F]+)", table)[marker_id], 16)
    bit_x = {int(i): int(v) for i, v in re.findall(r"tf->bit_x\[(\d+)\] = (-?\d+);", src)}
    bit_y = {int(i): int(v) for i, v in re.findall(r"tf->bit_y\[(\d+)\] = (-?\d+);", src)}

    cells = np.full((total, total), 128, np.uint8)
    b = (total - border) // 2  # first cell of the border square
    inner, outer = (255, 0) if reversed_border else (0, 255)
    # The border square's outline, and the ring just outside it.
    for lo, hi, value in ((b, b + border - 1, inner), (b - 1, b + border, outer)):
        if lo < 0 or hi >= total:
            continue
        cells[lo, lo : hi + 1] = cells[hi, lo : hi + 1] = value
        cells[lo : hi + 1, lo] = cells[lo : hi + 1, hi] = value
    for i in range(nbits):  # most significant bit first; 1 = white
        white = (code >> (nbits - 1 - i)) & 1
        cells[b + bit_y[i], b + bit_x[i]] = 255 if white else 0
    return cells


def render_apriltag3(family: str, marker_id: int) -> np.ndarray:
    cells = apriltag3_cells(family, marker_id)
    cells[cells == 128] = 255  # outside the tag (circle families' corners): paper
    marker = cv2.resize(cells, (MARKER_PX, MARKER_PX), interpolation=cv2.INTER_NEAREST)
    size = MARKER_PX + 2 * MARGIN_PX
    img = np.full((size + LABEL_PX, size), 255, np.uint8)
    img[MARGIN_PX : MARGIN_PX + MARKER_PX, MARGIN_PX : MARGIN_PX + MARKER_PX] = marker
    cv2.putText(img, f"{family} #{marker_id}", (MARGIN_PX, size + 20),
                cv2.FONT_HERSHEY_SIMPLEX, 1.0, 0, 2, cv2.LINE_AA)
    return img


def main() -> None:
    out_dir = sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.dirname(__file__), "markers")
    os.makedirs(out_dir, exist_ok=True)
    tiles = []
    for family, dict_id, marker_id in MARKERS:
        img = render(family, dict_id, marker_id)
        path = os.path.join(out_dir, f"{family}_{marker_id}.png")
        cv2.imwrite(path, img)
        tiles.append(img)
        print(path)
    for family, marker_id in APRILTAG3_MARKERS:
        img = render_apriltag3(family, marker_id)
        path = os.path.join(out_dir, f"{family}_{marker_id}.png")
        cv2.imwrite(path, img)
        tiles.append(img)
        print(path)
    # Sheet: 5 columns x 3 rows.
    rows = [np.hstack(tiles[i : i + 5]) for i in range(0, len(tiles), 5)]
    sheet = np.vstack(rows)
    sheet_path = os.path.join(out_dir, "sheet_all.png")
    cv2.imwrite(sheet_path, sheet)
    print(sheet_path)


if __name__ == "__main__":
    main()
