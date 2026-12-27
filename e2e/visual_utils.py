"""Pure Pillow 13 image analysis utilities for Alphabet Puzzle E2E."""

from __future__ import annotations

import base64
from io import BytesIO
import math
from pathlib import Path

from PIL import Image, ImageChops, ImageCms, ImageStat

from expected_data import TABLE_RGB


def decode_png_bytes(raw: bytes) -> Image.Image:
    """Decode PNG bytes into a loaded Pillow Image."""
    with Image.open(BytesIO(raw)) as img:
        img.load()
        return img.copy()


def decode_data_url_png(data_url: str) -> Image.Image:
    """Decode a data:image/png;base64,... string into a Pillow Image."""
    prefix = "data:image/png;base64,"
    if not data_url.startswith(prefix):
        raise ValueError(f"Expected PNG data URL, got: {data_url[:40]!r}")
    raw = base64.b64decode(data_url[len(prefix) :])
    return decode_png_bytes(raw)


def color_distance(
    c1: tuple[int, int, int], c2: tuple[int, int, int]
) -> float:
    """Return Euclidean distance between two RGB tuples."""
    return math.sqrt(
        (c1[0] - c2[0]) ** 2
        + (c1[1] - c2[1]) ** 2
        + (c1[2] - c2[2]) ** 2
    )


def count_unique_colors(img: Image.Image, max_dim: int = 256) -> int:
    """Count distinct RGB colors on a bounded thumbnail via getcolors."""
    thumb = img.convert("RGB")
    thumb.thumbnail((max_dim, max_dim))
    colors = thumb.getcolors(maxcolors=max_dim * max_dim + 1)
    return len(colors) if colors is not None else max_dim * max_dim


def image_stats(img: Image.Image) -> dict[str, float | int]:
    """Compute opacity, non-blank ratio, RGB stddev, and color richness."""
    rgba = img.convert("RGBA")
    rgba.thumbnail((256, 256))
    pixels = list(rgba.get_flattened_data())
    total = max(len(pixels), 1)
    opaque = sum(1 for _, _, _, a in pixels if a > 10)
    non_zero = sum(
        1 for r, g, b, a in pixels if a > 10 and (r + g + b) > 12
    )
    rgb_std = sum(ImageStat.Stat(img.convert("RGB")).stddev) / 3.0
    return {
        "width": img.width,
        "height": img.height,
        "opaque_ratio": opaque / total,
        "non_blank_ratio": non_zero / total,
        "rgb_std": rgb_std,
        "unique_colors": count_unique_colors(img),
    }


def frame_diff_ratio(
    img_a: Image.Image, img_b: Image.Image, threshold: int = 12
) -> float:
    """Return fraction of pixels differing by > threshold in RGB channels."""
    rgb_a = img_a.convert("RGB")
    rgb_b = img_b.convert("RGB")
    if rgb_b.size != rgb_a.size:
        rgb_b = rgb_b.resize(rgb_a.size)
    diff = ImageChops.difference(rgb_a, rgb_b)
    diff.thumbnail((256, 256))
    pixels = list(diff.get_flattened_data())
    changed = sum(1 for r, g, b in pixels if max(r, g, b) > threshold)
    return changed / max(len(pixels), 1)


def is_srgb_not_display_p3(img: Image.Image) -> bool:
    """Return True iff image has no Display P3 ICC profile."""
    icc = img.info.get("icc_profile")
    if not icc:
        return True
    if b"display p3" in icc.lower():
        return False
    try:
        profile = ImageCms.ImageCmsProfile(BytesIO(icc))
        desc = (ImageCms.getProfileDescription(profile) or "").lower()
        return "display p3" not in desc and "dci-p3" not in desc
    except Exception:
        return True


def median_rgb(img: Image.Image) -> tuple[int, int, int]:
    """Compute per-channel median RGB tuple via ImageStat."""
    med = ImageStat.Stat(img.convert("RGB")).median
    return (int(med[0]), int(med[1]), int(med[2]))


def right_border_wood_ratio(
    img: Image.Image, strip_px: int = 8, tol: float = 42.0
) -> float:
    """Fraction of pixels in right-edge strip matching brown wood sliver."""
    w, h = img.size
    strip = img.convert("RGB").crop((max(0, w - strip_px), 0, w, h))
    pixels = list(strip.get_flattened_data())
    wood_px = sum(
        1 for px in pixels if color_distance(px, TABLE_RGB) <= tol
    )
    return wood_px / max(len(pixels), 1)


def palette_presence(
    img: Image.Image,
    targets: dict[str, tuple[int, int, int]],
    tol: float = 68.0,
) -> dict[str, float]:
    """Compute fraction of pixels near each named target RGB color."""
    thumb = img.convert("RGB")
    thumb.thumbnail((256, 256))
    pixels = list(thumb.get_flattened_data())
    total = max(len(pixels), 1)
    result: dict[str, float] = {}
    for name, target in targets.items():
        hits = sum(1 for px in pixels if color_distance(px, target) <= tol)
        result[name] = hits / total
    return result


def _coarse_rgb_hist(img: Image.Image, bins: int = 16) -> list[float]:
    """Build a normalized 3*bins RGB channel histogram."""
    thumb = img.convert("RGB")
    thumb.thumbnail((256, 256))
    raw = thumb.histogram()
    step = 256 // bins
    vec: list[float] = []
    for ch in range(3):
        offset = ch * 256
        for b in range(bins):
            lo = offset + b * step
            vec.append(float(sum(raw[lo : lo + step])))
    norm = math.sqrt(sum(v * v for v in vec)) or 1.0
    return [v / norm for v in vec]


def rgb_histogram_similarity(img_a: Image.Image, img_b: Image.Image) -> float:
    """Return cosine similarity in [0, 1] of coarse RGB channel histograms."""
    ha = _coarse_rgb_hist(img_a)
    hb = _coarse_rgb_hist(img_b)
    return sum(a * b for a, b in zip(ha, hb))


def save_png_artifact(
    img: Image.Image, dest_dir: Path, filename: str
) -> Path:
    """Save a Pillow Image as PNG under dest_dir and return its path."""
    dest_dir.mkdir(parents=True, exist_ok=True)
    out_path = dest_dir / filename
    img.save(out_path, format="PNG")
    return out_path
