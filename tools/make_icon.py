"""Generate the MarkerCheck Android launcher icon (adaptive + legacy PNGs).

Design: the Scan tab glyph (shared/.../ui/Icons.kt, "marker": a rounded
square outline with four inner cells) in white on a dark slate background, so
the launcher icon and the in-app Scan tab match.

Run (from the repo root):
  uv run --no-project --with pillow python -I tools/make_icon.py
Writes into androidApp/src/main/res/ (preview: tools/markers/icon_preview.png).
"""

from pathlib import Path

from PIL import Image, ImageDraw

RES = Path(__file__).resolve().parent.parent / "androidApp/src/main/res"

BACKGROUND = (38, 44, 58)  # slate
GLYPH = (255, 255, 255)

# The Scan tab glyph, in its 24-unit viewBox (keep in sync with Icons.kt).
GLYPH_OUTLINE = (3, 3, 18, 18)  # x, y, w, h of the stroked square
GLYPH_RADIUS = 1.5
GLYPH_STROKE = 3
GLYPH_CELLS = [(7.5, 7.5), (13.5, 7.5), (10.5, 10.5), (7.5, 13.5)]  # 3x3 each
GLYPH_CELL = 3
# Glyph outer edge (21 viewBox units) drawn this wide in icon units.
GLYPH_SIZE = 46

# Adaptive icons are 108 units; launchers may mask everything outside a
# 66-unit circle, so the artwork stays within it.
UNITS = 108
SS = 16  # supersampling factor for smooth edges

DENSITIES = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}


def draw_artwork(
    d: ImageDraw.ImageDraw, u: float, mono: bool, hole: tuple = (0, 0, 0, 0)
) -> None:
    """Draws the Scan glyph centred on the 108-unit canvas; u = pixels per unit."""
    k = GLYPH_SIZE / (GLYPH_OUTLINE[2] + GLYPH_STROKE)  # icon units per glyph unit
    off = UNITS / 2 - 12 * k  # glyph viewBox centre (12, 12) -> canvas centre

    def pt(v: float) -> float:
        return (off + v * k) * u

    color = (255, 255, 255, 255) if mono else GLYPH
    x, y, w, h = GLYPH_OUTLINE
    hs = GLYPH_STROKE / 2
    # Stroked rounded square = outer filled shape minus inner shape.
    d.rounded_rectangle(
        [pt(x - hs), pt(y - hs), pt(x + w + hs), pt(y + h + hs)],
        radius=(GLYPH_RADIUS + hs) * k * u, fill=color)
    d.rounded_rectangle(
        [pt(x + hs), pt(y + hs), pt(x + w - hs), pt(y + h - hs)],
        radius=max(GLYPH_RADIUS - hs, 0) * k * u, fill=hole)
    for cx, cy in GLYPH_CELLS:
        d.rectangle([pt(cx), pt(cy), pt(cx + GLYPH_CELL), pt(cy + GLYPH_CELL)], fill=color)


def layer(px: int, mono: bool = False, background: bool = False) -> Image.Image:
    big = px * SS
    img = Image.new("RGBA", (big, big), BACKGROUND + (255,) if background else (0, 0, 0, 0))
    hole = BACKGROUND + (255,) if background else (0, 0, 0, 0)
    draw_artwork(ImageDraw.Draw(img), big / UNITS, mono, hole)
    return img.resize((px, px), Image.LANCZOS)


def legacy(px: int, round_: bool) -> Image.Image:
    """Pre-Android-8 icon: full-bleed artwork in a rounded square or circle."""
    big = px * SS
    # Legacy icons show the middle 72 of the 108 units.
    full = layer(int(round(px * UNITS / 72)), background=True)
    full = full.resize((big * UNITS // 72, big * UNITS // 72), Image.LANCZOS)
    off = (full.width - big) // 2
    art = full.crop((off, off, off + big, off + big))
    mask = Image.new("L", (big, big), 0)
    md = ImageDraw.Draw(mask)
    if round_:
        md.ellipse([0, 0, big - 1, big - 1], fill=255)
    else:
        md.rounded_rectangle([0, 0, big - 1, big - 1], radius=big * 0.18, fill=255)
    out = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    out.paste(art, (0, 0), mask)
    return out.resize((px, px), Image.LANCZOS)


def main() -> None:
    for name, scale in DENSITIES.items():
        folder = RES / f"mipmap-{name}"
        folder.mkdir(parents=True, exist_ok=True)
        fg = round(108 * scale)
        layer(fg).save(folder / "ic_launcher_foreground.png")
        layer(fg, mono=True).save(folder / "ic_launcher_monochrome.png")
        px = round(48 * scale)
        legacy(px, round_=False).save(folder / "ic_launcher.png")
        legacy(px, round_=True).save(folder / "ic_launcher_round.png")

    anydpi = RES / "mipmap-anydpi-v26"
    anydpi.mkdir(exist_ok=True)
    xml = """<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/ic_launcher_background" />
    <foreground android:drawable="@mipmap/ic_launcher_foreground" />
    <monochrome android:drawable="@mipmap/ic_launcher_monochrome" />
</adaptive-icon>
"""
    (anydpi / "ic_launcher.xml").write_text(xml)
    (anydpi / "ic_launcher_round.xml").write_text(xml)
    r, g, b = BACKGROUND
    (RES / "values/ic_launcher_background.xml").write_text(
        f"""<?xml version="1.0" encoding="utf-8"?>
<resources>
    <color name="ic_launcher_background">#{r:02X}{g:02X}{b:02X}</color>
</resources>
""")
    # Preview sheet for review (not used by the app): legacy square, round, themed.
    prev = Image.new("RGBA", (3 * 220, 220), (240, 240, 240, 255))
    prev.paste(legacy(192, False), (14, 14), legacy(192, False))
    prev.paste(legacy(192, True), (234, 14), legacy(192, True))
    mono = layer(192, mono=True)
    dark = Image.new("RGBA", (192, 192), (60, 60, 70, 255))
    dark.paste(mono, (0, 0), mono)
    prev.paste(dark, (454, 14))
    out = Path(__file__).resolve().parent / "markers"  # gitignored
    out.mkdir(exist_ok=True)
    prev.save(out / "icon_preview.png")
    print("icons written to", RES)


if __name__ == "__main__":
    main()
