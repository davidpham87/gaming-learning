#!/usr/bin/env python3
"""Restore the missing descender hook on the printed lowercase 'j' (piece J).

The physical French alphabet puzzle board misprinted a blue 'i' in the
top-right corner of the J piece (p-1-4), omitting the bottom curved hook.
This pure-Pillow helper draws a matching rounded-cap hook in the exact core
ink color of the stem with 4x supersampling and slight print softness.
"""

from __future__ import annotations

import argparse
import math
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter

BOARD_SIZE = (2048, 2048)
HOOK_CHECK_BOX = (1992, 574, 2012, 594)
STEM_SAMPLE_BOX = (2006, 534, 2014, 548)
STROKE_RADIUS = 8.9
SUPERSAMPLE = 4


def _is_blue(rgb: tuple[int, int, int]) -> bool:
    return rgb[2] - rgb[0] > 45 and rgb[1] > 45


def _flat_pixels(img: Image.Image) -> list[tuple[int, int, int]]:
    if hasattr(img, "get_flattened_data"):
        return list(img.get_flattened_data())
    return list(img.getdata())


def has_lowercase_j_hook(board: Image.Image) -> bool:
    """Return True when the blue lowercase 'j' descender hook is present."""
    if board.size != BOARD_SIZE:
        return True
    crop = board.convert("RGB").crop(HOOK_CHECK_BOX)
    blue_count = sum(1 for px in _flat_pixels(crop) if _is_blue(px))
    return blue_count >= 90


def _sample_ink_color(board: Image.Image) -> tuple[int, int, int]:
    crop = board.convert("RGB").crop(STEM_SAMPLE_BOX)
    pixels = _flat_pixels(crop)
    if not pixels:
        return (2, 95, 144)
    n = len(pixels) // 2
    rs = sorted(p[0] for p in pixels)
    gs = sorted(p[1] for p in pixels)
    bs = sorted(p[2] for p in pixels)
    return (rs[n], gs[n], bs[n])


def _hook_centerline() -> list[tuple[float, float]]:
    """Return smooth centerline points from stem into the left J-hook."""
    pts: list[tuple[float, float]] = [
        (2010.25, 540.0 + 0.5 * i) for i in range(53)
    ]
    cx, cy, rx, ry = 1998.25, 566.0, 12.0, 20.5
    steps = 48
    for i in range(1, steps + 1):
        # 0 deg (right, stem) -> 90 deg (bottom) -> 112 deg (hook tip)
        ang = math.radians(112.0 * i / steps)
        pts.append((cx + rx * math.cos(ang), cy + ry * math.sin(ang)))
    return pts


def _draw_hook_mask(roi_box: tuple[int, int, int, int]) -> Image.Image:
    x0, y0, x1, y1 = roi_box
    ss = SUPERSAMPLE
    w, h = (x1 - x0) * ss, (y1 - y0) * ss
    mask = Image.new("L", (w, h), 0)
    draw = ImageDraw.Draw(mask)
    rad = STROKE_RADIUS * ss
    for bx, by in _hook_centerline():
        sx, sy = (bx - x0) * ss, (by - y0) * ss
        draw.ellipse((sx - rad, sy - rad, sx + rad, sy + rad), fill=255)
    soft = mask.resize((x1 - x0, y1 - y0), Image.Resampling.LANCZOS)
    soft = soft.filter(ImageFilter.GaussianBlur(radius=0.8))
    return _feather_top(soft, 10)


def _feather_top(mask: Image.Image, rows: int) -> Image.Image:
    out = mask.copy()
    px = out.load()
    w = out.width
    for y in range(min(rows, out.height)):
        factor = (y + 1) / (rows + 1)
        for x in range(w):
            px[x, y] = int(px[x, y] * factor)
    return out


def restore_lowercase_j(board: Image.Image) -> Image.Image:
    """Restore missing lowercase 'j' hook on a 2048x2048 alphabet board."""
    if board.size != BOARD_SIZE or has_lowercase_j_hook(board):
        return board.copy()
    out = board.convert("RGB").copy()
    roi_box = (1972, 544, 2034, 608)
    ink = _sample_ink_color(out)
    mask = _draw_hook_mask(roi_box)
    overlay = Image.new("RGB", mask.size, ink)
    out.paste(overlay, (roi_box[0], roi_box[1]), mask)
    return out


def save_before_after(
    before: Image.Image, after: Image.Image, out_path: Path
) -> None:
    """Save a 3x zoomed side-by-side comparison of the lowercase j corner."""
    box = (1900, 420, 2048, 630)
    w, h, gap = (box[2] - box[0]) * 3, (box[3] - box[1]) * 3, 16
    panel = Image.new("RGB", (w * 2 + gap, h + 32), (28, 28, 32))
    res = Image.Resampling.LANCZOS
    panel.paste(before.crop(box).resize((w, h), res), (0, 32))
    panel.paste(after.crop(box).resize((w, h), res), (w + gap, 32))
    draw = ImageDraw.Draw(panel)
    draw.text((12, 8), "BEFORE (printed 'i')", fill=(255, 220, 140))
    draw.text((w + gap + 12, 8), "AFTER (restored 'j')", fill=(150, 255, 170))
    out_path.parent.mkdir(parents=True, exist_ok=True)
    panel.save(out_path)


def _parse_args() -> argparse.Namespace:
    ap = argparse.ArgumentParser(description="Restore lowercase j on J piece.")
    ap.add_argument(
        "--board",
        default="docs/assets/puzzles/alphabet-board.webp",
        help="Path to 2048x2048 alphabet-board.webp",
    )
    ap.add_argument("--dry-run", action="store_true")
    ap.add_argument("--compare", default=None, help="Optional side-by-side PNG")
    return ap.parse_args()


def main() -> None:
    args = _parse_args()
    path = Path(args.board)
    src = Image.open(path)
    icc = src.info.get("icc_profile")
    dst = restore_lowercase_j(src)
    if args.compare:
        save_before_after(src, dst, Path(args.compare))
    if not args.dry_run:
        save_kw = {"format": "WEBP", "quality": 95, "method": 6}
        if icc:
            save_kw["icc_profile"] = icc
        dst.save(path, **save_kw)
    print(f"Restored lowercase j: hook_present={has_lowercase_j_hook(dst)}")


if __name__ == "__main__":
    main()
