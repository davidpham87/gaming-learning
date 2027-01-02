"""Recursive Grid-BSP Divide-and-Conquer Alphabet Jigsaw Seam Extractor."""

from __future__ import annotations

import argparse
import io
import json
import math
import os
import sys
from pathlib import Path
from typing import Any

import cv2
import cytoolz as tz
import numpy as np
import pillow_heif
from PIL import Image, ImageCms as Cms, ImageDraw
from scipy import ndimage as ndi
from scipy.sparse import csgraph as csg, csr_matrix
from shapely.geometry import Polygon

if (sd := str(Path(__file__).resolve().parent)) not in sys.path:
    sys.path.insert(0, sd)
from fix_lowercase_j import restore_lowercase_j  # noqa: E402
from inpaint_board import restore_qr_tear, save_qr_before_after  # noqa: E402

SCRATCH = "/home/antigravity/.gemini/jetski/scratch/teamwork_tmp"
DEFAULT_INPUT = f"{SCRATCH}/alphabet_puzzle_survey/IMG_2934.HEIC"
BOARD_CFG: dict[str, Any] = {
    "rows": 5, "cols": 5, "width": 2048, "height": 2048,
    "source_size": (3984, 3967), "source_crop": [4, 0, 3972, 3964],
    "image_url": "./assets/puzzles/alphabet-board.webp", "vw_cell_ratio": 0.491,
    "paper_hex": "#d6cdc1", "cardboard_hex": "#8d7b60", "table_hex": "#9e6f41", "print_hex": "#225786",
}
H_TRUTH = ("^v^vv", "^vvvv", "vvv^^", "v^vvv")
V_TRUTH = ("><<>", ">>><", "><><", ">>><", "<><<")
TAB_SYMS = {"^": "up", "v": "down", "<": "left", ">": "right"}
DEPTH_COLORS = ((220, 38, 38), (37, 99, 235), (22, 163, 74), (217, 119, 6), (147, 51, 234))
LETTER_SPECS = (
    (0, 0, "A", "#a32c15", ("abeille", "avion", "arbre"), "avion", "a"),
    (0, 1, "B", "#116797", ("botte", "baleine"), "baleine", "bé"),
    (0, 2, "C", "#be5b14", ("cerises", "canard", "carotte"), "canard", "cé"),
    (0, 3, "D", "#5e7425", ("dé", "dauphin"), "dauphin", "dé"),
    (0, 4, "E", "#ba4221", ("escargot", "éléphant"), "escargot", "e"),
    (1, 0, "F", "#b33359", ("feuille", "fromage", "faon"), "fromage", "èf"),
    (1, 1, "G", "#b73617", ("genêt", "grenouille", "girafe"), "girafe", "gé"),
    (1, 2, "H", "#b72e17", ("hélicoptère", "hippopotame"), "hippopotame", "ache"),
    (1, 3, "I", "#1e70a1", ("iris", "igloo"), "igloo", "i"),
    (1, 4, "J", "#bc3521", ("jambon", "jockey"), "jambon", "ji"),
    (2, 0, "K", "#b43619", ("kart", "koala"), "koala", "ka"),
    (2, 1, "L", "#3a5b23", ("lapin", "lune", "lion"), "lune", "elle"),
    (2, 2, "M", "#bd3218", ("mouton", "marin"), "mouton", "emme"),
    (2, 3, "N", "#637b26", ("nuages", "navet"), "nuage", "enne"),
    (2, 4, "O", "#2f5b35", ("ours", "orange"), "orange", "o"),
    (3, 0, "P", "#b4496a", ("papillon", "poire"), "papillon", "pé"),
    (3, 1, "Q", "#932b53", ("queue", "quai"), "quai", "ku"),
    (3, 2, "R", "#3e715d", ("raisin", "rat"), "raisin", "erre"),
    (3, 3, "S", "#76381f", ("salade", "soleil"), "soleil", "esse"),
    (3, 4, "T", "#c6506b", ("train", "tambour"), "train", "té"),
    (4, 0, "U", "#0d5b54", ("uniforme", "usine"), "usine", "u"),
    (4, 1, "V", "#8e3c62", ("vache",), "vache", "vé"),
    (4, 1, "W", "#b63f1c", ("wagon",), "wagon", "double vé"),
    (4, 2, "X", "#346a9d", ("xylophone",), "xylophone", "ixe"),
    (4, 3, "Y", "#b92d1e", ("yo-yo", "yacht"), "yo-yo", "i grec"),
    (4, 4, "Z", "#ce781d", ("zèbre",), "zèbre", "zède"),
)

class Kw(str):
    """EDN keyword tag."""

def prefix_keys(d: dict, pfx: str, kws: tuple[str, ...] = ()) -> dict:
    return {Kw(f"{pfx}/{k.replace('_', '-')}"): (Kw(v) if k in kws and v else v)
            for k, v in d.items()}

def apply_srgb_icc(img: Image.Image, src_icc: bytes | None) -> Image.Image:
    if not src_icc:
        return img
    sp, dp = Cms.ImageCmsProfile(io.BytesIO(src_icc)), Cms.createProfile("sRGB")
    return Cms.profileToProfile(img, sp, dp, Cms.Intent.RELATIVE_COLORIMETRIC, "RGB")

def decode_heic_srgb(path: Path) -> tuple[Image.Image, bytes | None, bytes]:
    pillow_heif.register_heif_opener()
    raw = Image.open(path)
    src_icc = raw.info.get("icc_profile")
    srgb = Cms.ImageCmsProfile(Cms.createProfile("sRGB")).tobytes()
    return apply_srgb_icc(raw.convert("RGB"), src_icc), src_icc, srgb

def prepare_board_image(img: Image.Image, cfg: dict[str, Any]) -> Image.Image:
    im = img.crop(cfg["source_crop"]) if img.size == cfg["source_size"] else img
    return im.resize((cfg["width"], cfg["height"]), Image.Resampling.LANCZOS)

def hex_p3_to_srgb(hex_color: str, src_icc: bytes | None) -> str:
    if not src_icc:
        return hex_color
    im = apply_srgb_icc(Image.new("RGB", (1, 1), tuple(bytes.fromhex(hex_color[1:]))), src_icc)
    return "#{:02x}{:02x}{:02x}".format(*im.getpixel((0, 0)))

def disk(rad: int) -> np.ndarray:
    yy, xx = np.ogrid[-rad : rad + 1, -rad : rad + 1]
    return (xx * xx + yy * yy) <= rad * rad

def downsample_work_rgb(img: Image.Image) -> tuple[np.ndarray, float]:
    arr = np.asarray(img, dtype=np.float64)
    h, w, _ = arr.shape
    if h >= 2048 and w >= 2048 and h % 2 == 0 and w % 2 == 0:
        return arr.reshape(h // 2, 2, w // 2, 2, 3).mean(axis=(1, 3)), 2.0
    return arr, 1.0

def chroma_at_local_min(lum: np.ndarray, ch: np.ndarray) -> np.ndarray:
    sw = np.lib.stride_tricks.sliding_window_view
    ls = sw(np.pad(lum, 1, mode="edge"), (3, 3)).reshape(*lum.shape, 9)
    cs = sw(np.pad(ch, 1, mode="edge"), (3, 3)).reshape(*ch.shape, 9)
    return np.take_along_axis(cs, np.argmin(ls, 2)[..., None], 2)[..., 0]

def compute_morph(rgb: np.ndarray) -> tuple:
    med = np.maximum(np.median(rgb.reshape(-1, 3), axis=0), 1.0)
    wb, lum = rgb * (float(med.mean()) / med), rgb @ np.array([0.2126, 0.7152, 0.0722])
    ch = wb.max(axis=2) - wb.min(axis=2)
    fp3, fp4, fp5 = disk(3), disk(4), disk(5)
    op, cl = ndi.grey_opening, ndi.grey_closing
    bh_s, bh_b = cl(lum, footprint=fp3) - lum, cl(lum, footprint=fp5) - lum
    th = lum - op(lum, footprint=fp4)
    spec = ndi.maximum_filter(np.maximum(0.0, th), footprint=fp3)
    lmax = ndi.maximum_filter(lum, footprint=fp5)
    grad = np.hypot(ndi.sobel(lum, 1) / 8.0, ndi.sobel(lum, 0) / 8.0)
    ch_th = [wb[:, :, i] - op(wb[:, :, i], footprint=fp3) for i in range(3)]
    return lum, ch, bh_s, bh_b, th, spec, lmax, grad, np.maximum(0.0, np.minimum.reduce(ch_th))

def compute_seam_cost_map(rgb: np.ndarray) -> dict[str, np.ndarray]:
    lum, ch, bh_s, bh_b, th, spec, lmax, grad, th_m = compute_morph(rgb)
    bh_c = 0.65 * np.minimum(bh_s, 70.0) + 0.35 * np.minimum(bh_b, 80.0)
    gate = np.clip(bh_c / 8.0, 0.0, 1.0)
    spec_b, grad_b = np.clip(spec, 0, 45) * gate, np.clip(grad, 0, 40) * gate
    l_exc = np.clip((lum - (float(np.median(lum)) + 4.0)) / 10.0, 0.0, 1.0)
    glare = np.clip(th - 5.0, 0.0, 45.0) * l_exc * np.exp(-np.maximum(0.0, ch - 22.0) / 18.0)
    art_gl = np.clip(th_m - 12.0, 0.0, 45.0) * np.clip((ch - 45.0) / 20.0, 0.0, 1.0)
    c_dark = np.maximum(ch, chroma_at_local_min(lum, ch))
    b_w = 0.50 + 0.50 * np.clip((lmax - 90.0) / 70.0, 0.0, 1.0)
    c_w = 0.18 + 0.82 * np.exp(-np.maximum(0.0, c_dark - 18.0) / 20.0)
    sp_w = 0.60 * spec_b * (0.55 + 0.45 * c_w)
    g_v = ((bh_c + 0.25 * grad_b) * c_w + sp_w + 1.6 * glare + 1.3 * art_gl) * b_w
    cost = 0.020 + 0.980 * np.exp(-((np.maximum(0.0, g_v) / 26.0) ** 1.6))
    return {"lum": lum, "chroma": ch, "bh_s": bh_s, "cost_map": cost}

def compute_dir_sig(lum, damp, csz, osz):
    bh = ndi.grey_closing(lum, size=csz) - lum
    sp = ndi.maximum_filter(np.maximum(0.0, lum - ndi.grey_opening(lum, size=osz)), size=csz)
    return np.minimum(ndi.gaussian_filter(np.clip(bh + 0.30 * sp, 0.0, 80.0) * damp, 0.8), 35.0)

def refine_junction(cs_v, cs_h, bh_s, nx: int, ny: int) -> tuple[float, float]:
    h, w = bh_s.shape
    y0, y1, x0, x1 = max(32, ny - 28), min(h - 32, ny + 29), max(32, nx - 28), min(w - 32, nx + 29)
    u = (cs_v[y0 - 4 : y1 - 4, x0:x1] - cs_v[y0 - 32 : y1 - 32, x0:x1]) / 28.0
    d = (cs_v[y0 + 32 : y1 + 32, x0:x1] - cs_v[y0 + 4 : y1 + 4, x0:x1]) / 28.0
    lf = (cs_h[y0:y1, x0 - 4 : x1 - 4] - cs_h[y0:y1, x0 - 32 : x1 - 32]) / 28.0
    rt = (cs_h[y0:y1, x0 + 32 : x1 + 32] - cs_h[y0:y1, x0 + 4 : x1 + 4]) / 28.0
    sc = (np.log1p(u) + np.log1p(d) + np.log1p(lf) + np.log1p(rt)
          + 0.35 * np.log1p(np.minimum(bh_s[y0:y1, x0:x1], 40.0)))
    by, bx = np.unravel_index(int(np.argmax(sc)), sc.shape)
    return float(x0 + bx), float(y0 + by)

def guard_bilinear(inner: dict) -> dict:
    keys = sorted(inner)
    if len(keys) < 4:
        return inner
    mat = np.array([[1.0, r, c, r * c] for r, c in keys], dtype=np.float64)
    xy = np.array([inner[k] for k in keys], dtype=np.float64)
    pr = mat @ np.linalg.lstsq(mat, xy, rcond=None)[0]
    return {k: (float(pr[i, 0]), float(pr[i, 1])) if math.dist(xy[i], pr[i]) > 12.5 else inner[k]
            for i, k in enumerate(keys)}

def find_border(sig, cen: float, slc: slice, axis: int) -> float:
    prof = sig[slc, :].mean(axis=0) if axis == 0 else sig[:, slc].mean(axis=1)
    lo, hi = max(1, int(round(cen)) - 12), min(len(prof) - 2, int(round(cen)) + 12)
    idxs = np.arange(lo, hi + 1, dtype=np.float64)
    return float(idxs[int(np.argmax(prof[lo : hi + 1] - 0.05 * (idxs - cen) ** 2))])

def attach_and_scale(inner, v_s, h_s, rows: int, cols: int, scale: float):
    h, w, fb = v_s.shape[0], v_s.shape[1], find_border
    w1, h1, s0, sh, sw = float(w - 1), float(h - 1), slice(0, 36), slice(h - 36, h), slice(w - 36, w)
    top = {(0, c): (fb(v_s, inner[(1, c)][0], s0, 0), 0.0) for c in range(1, cols)}
    bot = {(rows, c): (fb(v_s, inner[(rows - 1, c)][0], sh, 0), h1) for c in range(1, cols)}
    lft = {(r, 0): (0.0, fb(h_s, inner[(r, 1)][1], s0, 1)) for r in range(1, rows)}
    rgt = {(r, cols): (w1, fb(h_s, inner[(r, cols - 1)][1], sw, 1)) for r in range(1, rows)}
    gw = {**inner, **top, **bot, **lft, **rgt, (0, 0): (0.0, 0.0),
          (0, cols): (w1, 0.0), (rows, 0): (0.0, h1), (rows, cols): (w1, h1)}
    bw, bh = w * scale, h * scale
    gb = {(r, c): (0.0 if c == 0 else (bw if c == cols else round(x * scale, 2)),
                   0.0 if r == 0 else (bh if r == rows else round(y * scale, 2)))
          for (r, c), (x, y) in gw.items()}
    return gw, gb

def build_junction_grid(feats, rows: int, cols: int, scale: float) -> tuple:
    lum, ch, bh_s, ds = feats["lum"], feats["chroma"], feats["bh_s"], compute_dir_sig
    h, w = lum.shape
    damp = np.exp(-np.maximum(0.0, ch - 35.0) / 60.0)
    v_s, h_s = ds(lum, damp, (1, 7), (1, 9)), ds(lum, damp, (7, 1), (9, 1))
    cs_v = np.pad(np.cumsum(v_s, axis=0), ((1, 0), (0, 0)))
    cs_h = np.pad(np.cumsum(h_s, axis=1), ((0, 0), (1, 0)))
    inner = {(r, c): refine_junction(cs_v, cs_h, bh_s, int(w * c / cols), int(h * r / rows))
             for r in range(1, rows) for c in range(1, cols)}
    return attach_and_scale(guard_bilinear(inner), v_s, h_s, rows, cols, scale)

def build_corridor_graph(eff, blk) -> csr_matrix:
    h, w = eff.shape
    ids, dg, out = np.arange(h * w, dtype=np.int32).reshape(h, w), 2.0**0.5, []
    for dy, dx, st in ((0, 1, 1.0), (1, 0, 1.0), (1, 1, dg), (1, -1, dg)):
        r0, r1 = slice(0, h - dy), slice(dy, h)
        c0 = slice(0, w - dx) if dx >= 0 else slice(-dx, w)
        c1 = slice(dx, w) if dx >= 0 else slice(0, w + dx)
        ok = (~blk[r0, c0]) & (~blk[r1, c1])
        out.append((ids[r0, c0][ok], ids[r1, c1][ok],
                    st * 0.5 * (eff[r0, c0][ok] + eff[r1, c1][ok])))
    us, vs, ws = (np.concatenate(xs) for xs in zip(*out))
    return csr_matrix((ws, (us, vs)), shape=(h * w, h * w))

def trace_path(pred: np.ndarray, si: int, di: int, rw: int) -> tuple[list[int], float]:
    nodes, cur, al, dg = [], di, 0.0, 2.0**0.5
    while cur >= 0 and cur != si:
        nodes.append(cur)
        nxt = int(pred[cur])
        if nxt < 0:
            return [si, di], 1.0
        al += dg if (cur // rw != nxt // rw and cur % rw != nxt % rw) else 1.0
        cur = nxt
    return [si] + nodes[::-1], max(al, 1.0)

def solve_barrier(roi, ux, vx, side, u_bar, slen, si, di) -> tuple:
    v, d_e = side * vx, np.minimum(ux, slen - ux)
    eff = np.where((v < -0.055 * slen) | (v > 0.295 * slen) | (ux < 0.0) | (ux > slen), roi + 2.5, roi)
    stem = (np.abs(ux - u_bar) <= 1.5) & (v <= 0.135 * slen)
    cap = (np.abs(ux - u_bar) <= 0.04 * slen) & (v >= 0.100 * slen) & (v <= 0.135 * slen)
    cone = (d_e <= 0.15 * slen) & (np.abs(vx) >= np.minimum(d_e, 0.075 * slen))
    blk = stem | cap | cone | (ux < -0.25) | (ux > slen + 0.25)
    rw = roi.shape[1]
    blk[si // rw, si % rw], blk[di // rw, di % rw] = False, False
    g = build_corridor_graph(eff, blk)
    dist, pred = csg.dijkstra(g, False, indices=si, return_predecessors=True)
    nodes, al = trace_path(pred, si, di, rw)
    return (float(dist[di]) / al, float(dist[di])), nodes

def prune_end_jogs(pts: list[list[float]], lim: float) -> list[list[float]]:
    if len(pts) <= 3:
        return pts
    s0, s1 = int(math.dist(pts[0], pts[1]) <= lim), int(math.dist(pts[-1], pts[-2]) <= lim)
    return [pts[0]] + pts[1 + s0 : len(pts) - 1 - s1] + [pts[-1]]

def reconstruct_simplify(nodes, rw, x0, y0, p0b, p1b, scale, eps) -> list:
    pts = [[round((x0 + i % rw) * scale, 2), round((y0 + i // rw) * scale, 2)] for i in nodes]
    pts[0], pts[-1] = [round(p0b[0], 2), round(p0b[1], 2)], [round(p1b[0], 2), round(p1b[1], 2)]
    if len(pts) <= 2 or eps <= 0.0:
        return pts
    simp = [[round(float(p[0]), 2), round(float(p[1]), 2)]
            for p in cv2.approxPolyDP(np.array(pts, dtype=np.float32).reshape(-1, 1, 2), eps, False).reshape(-1, 2)]
    return prune_end_jogs(simp, 1.5 * scale)

def corridor_roi(cmap, p0, p1):
    h, w, dx, dy = cmap.shape[0], cmap.shape[1], p1[0] - p0[0], p1[1] - p0[1]
    slen = max(1.0, math.hypot(dx, dy))
    pad = int(math.ceil(0.32 * slen)) + 4
    x0, x1 = max(0, int(min(p0[0], p1[0])) - pad), min(w, int(max(p0[0], p1[0])) + pad + 1)
    y0, y1 = max(0, int(min(p0[1], p1[1])) - pad), min(h, int(max(p0[1], p1[1])) + pad + 1)
    yy, xx = np.mgrid[y0:y1, x0:x1]
    tx, ty, rw = dx / slen, dy / slen, x1 - x0
    dx0, dy0 = xx - p0[0], yy - p0[1]
    si = int(round(p0[1]) - y0) * rw + int(round(p0[0]) - x0)
    di = int(round(p1[1]) - y0) * rw + int(round(p1[0]) - x0)
    return cmap[y0:y1, x0:x1], dx0 * tx + dy0 * ty, -dx0 * ty + dy0 * tx, slen, si, di, rw, x0, y0

def trace_seam_edge(cmap, p0w, p1w, p0b, p1b, scale, eps=1.5) -> list:
    roi, ux, vx, slen, si, di, rw, x0, y0 = corridor_roi(cmap, p0w, p1w)
    best = min((solve_barrier(roi, ux, vx, s, f * slen, slen, si, di)
                for s in (-1.0, 1.0) for f in (0.35, 0.425, 0.50, 0.575, 0.65)), key=lambda x: x[0])
    return reconstruct_simplify(best[1], rw, x0, y0, p0b, p1b, scale, eps)

def infer_tab_dir(pts: list[list[float]], orient: str) -> str:
    (x0, y0), (x1, y1) = pts[0], pts[-1]
    dx, dy = x1 - x0, y1 - y0
    peak = max(((x - x0) * -dy + (y - y0) * dx for x, y in pts), key=abs)
    pair = ("down", "up") if orient == "horizontal" else ("left", "right")
    return pair[0] if peak >= 0.0 else pair[1]

def trace_cut_line(ctx, axis: str, cut: int, lo: int, hi: int) -> list:
    joined, is_h = [], axis == "horizontal"
    for k in range(lo, hi):
        eid = f"h-{cut - 1}-{k}" if is_h else f"v-{k}-{cut - 1}"
        n0, n1 = ((cut, k), (cut, k + 1)) if is_h else ((k, cut), (k + 1, cut))
        if eid not in ctx["edges"]:
            pts = ctx["trace_fn"](eid, axis, n0, n1)
            ctx["edges"][eid] = {"id": eid, "orientation": axis, "points": pts,
                                 "row": cut - 1 if is_h else k, "col": k if is_h else cut - 1,
                                 "tab_dir": infer_tab_dir(pts, axis)}
        joined.extend(ctx["edges"][eid]["points"][bool(joined) :])
    return joined

def piece_contour(r: int, c: int, ctx: dict) -> tuple[dict, list]:
    rows, cols, gb, e = ctx["rows"], ctx["cols"], ctx["gb"], ctx["edges"]
    ids = {"top": f"border-t-{c}" if r == 0 else f"h-{r - 1}-{c}",
           "right": f"border-r-{r}" if c == cols - 1 else f"v-{r}-{c}",
           "bottom": f"border-b-{c}" if r == rows - 1 else f"h-{r}-{c}",
           "left": f"border-l-{r}" if c == 0 else f"v-{r}-{c - 1}"}
    p00, p01, p10, p11 = ([round(gb[k][0], 2), round(gb[k][1], 2)]
                          for k in ((r, c), (r, c + 1), (r + 1, c), (r + 1, c + 1)))
    top = [p00, p01] if r == 0 else e[ids["top"]]["points"]
    rgt = [p01, p11] if c == cols - 1 else e[ids["right"]]["points"]
    bot = [p10, p11] if r == rows - 1 else e[ids["bottom"]]["points"]
    lft = [p00, p10] if c == 0 else e[ids["left"]]["points"]
    return ids, top[:-1] + rgt[:-1] + bot[:0:-1] + lft[:0:-1]

def assemble_piece(r: int, c: int, ctx: dict) -> dict[str, Any]:
    eids, contour = piece_contour(r, c, ctx)
    poly = Polygon(contour)
    bx = [round(v, 2) for v in poly.bounds]
    letters = ctx["piece_letters"].get((r, c), [f"P{r}_{c}"])
    subs = None
    if letters == ["V", "W"]:
        y_t = 0.5 * (ctx["gb"][(r, c)][1] + ctx["gb"][(r, c + 1)][1])
        ym = round(y_t + ctx["vw_ratio"] * (bx[3] - y_t), 2)
        subs = [{"letter": "V", "bounds": [bx[0], bx[1], bx[2], ym], "split_y": ym},
                {"letter": "W", "bounds": [bx[0], ym, bx[2], bx[3]], "split_y": ym}]
    return {"id": f"p-{r}-{c}", "row": r, "col": c, "letters": letters,
            "label": " / ".join(letters), "bbox": bx, "contour": contour, "edges": eids,
            "centroid": [round(poly.centroid.x, 2), round(poly.centroid.y, 2)],
            "area": round(float(poly.area), 2), "sub_splits": subs}

def divide_region(r0, r1, c0, c1, depth, nid, ctx) -> tuple[dict, list]:
    base = {"id": nid, "bounds": [r0, r1, c0, c1], "depth": depth}
    if (r1 - r0) == 1 and (c1 - c0) == 1:
        pc = assemble_piece(r0, c0, ctx)
        return tz.merge(base, {"axis": "leaf", "cut_index": None, "seam_points": None,
                               "children": None, "piece_id": pc["id"]}), [pc]
    is_h = (r1 - r0) >= (c1 - c0)
    axis, cut = ("horizontal", (r0 + r1) // 2) if is_h else ("vertical", (c0 + c1) // 2)
    seam = trace_cut_line(ctx, axis, cut, c0 if is_h else r0, c1 if is_h else r1)
    bs = ((r0, cut, c0, c1), (cut, r1, c0, c1)) if is_h else ((r0, r1, c0, cut), (r0, r1, cut, c1))
    (n0, p0), (n1, p1) = (divide_region(*b, depth + 1, f"{nid}-{i}", ctx) for i, b in enumerate(bs))
    return tz.merge(base, {"axis": axis, "cut_index": cut, "seam_points": seam,
                           "children": [n0, n1]}), p0 + p1

def validate_extraction(pieces: list, edges: list, cfg: dict) -> dict:
    polys = [Polygon(p["contour"]) for p in pieces]
    tbls = {"horizontal": H_TRUTH, "vertical": V_TRUTH}
    errs = [f"{e['id']}:{e['tab_dir']}" for e in edges
            if e["tab_dir"] != TAB_SYMS[tbls[e["orientation"]][e["row"]][e["col"]]]]
    errs += [f"invalid:{p['id']}" for p, g in zip(pieces, polys) if not g.is_valid]
    pairs = ((a, b) for i, a in enumerate(polys) for b in polys[i + 1 :])
    ovlp = max((a.intersection(b).area for a, b in pairs), default=0.0)
    b_area = float(cfg["width"] * cfg["height"])
    a_err = abs(sum(g.area for g in polys) - b_area) / b_area
    errs += [f"ovlp={ovlp:.4f},a_err={a_err:.6f}"] if (ovlp > 1e-3 or a_err > 1e-3) else []
    return {"valid": not errs, "area_err": a_err, "max_ovlp": ovlp, "errors": errs}

def edn_str(val: Any, indent: int = 0) -> str:
    if val is None or isinstance(val, bool):
        return "nil" if val is None else ("true" if val else "false")
    if isinstance(val, (Kw, int)):
        return f":{val}" if isinstance(val, Kw) else str(val)
    if isinstance(val, float):
        s = f"{val:.2f}".rstrip("0").rstrip(".")
        return "0" if s in ("", "-", "-0") else s
    if isinstance(val, str):
        return json.dumps(val, ensure_ascii=False)
    if isinstance(val, (list, tuple)):
        return "[" + " ".join(edn_str(v, indent + 2) for v in val) + "]"
    pad = "\n" + " " * (indent + 1)
    kvs = (f"{edn_str(k, indent + 2)} {edn_str(v, indent + 2)}" for k, v in val.items())
    return "{" + pad.join(kvs) + "}"

def node_to_edn(n: dict) -> dict:
    kids = [node_to_edn(c) for c in n["children"]] if n["children"] else None
    return prefix_keys(tz.assoc(n, "children", kids), "node", ("axis", "piece_id"))

def piece_to_edn(p: dict) -> dict:
    subs = [prefix_keys(s, "sub", ("letter",)) for s in p["sub_splits"]] if p["sub_splits"] else None
    upd = tz.merge(p, {"letters": [Kw(x) for x in p["letters"]],
                       "edges": tz.keymap(Kw, p["edges"]), "sub_splits": subs})
    return prefix_keys(upd, "piece", ("id",))

def letter_to_edn(idx: int, spec: tuple, by_id: dict, src_icc) -> dict:
    r, c, up, p3, words, img_obj, spoken = spec
    pc = by_id[f"p-{r}-{c}"]
    sub = next((s["bounds"] for s in pc["sub_splits"] or () if s["letter"] == up), pc["bbox"])
    return prefix_keys({
        "id": up, "upper": up, "lower": None if up in ("V", "W") else up.lower(),
        "cursive": up.lower(), "cursive_hex": hex_p3_to_srgb(p3, src_icc), "words": list(words),
        "image_object": img_obj, "audio_phrase": f"{spoken}, comme {img_obj}",
        "piece_id": pc["id"], "sub_region": sub, "audio_id": f"ex-fr-alphabet-{idx:02d}-{up.lower()}",
    }, "letter", ("id", "piece_id"))

def build_manifest(tree, edges, pieces, cfg, src_icc) -> dict:
    b_keys = ("width", "height", "image_url", "source_crop",
              "paper_hex", "cardboard_hex", "table_hex", "print_hex")
    by_id = {p["id"]: p for p in pieces}
    return prefix_keys({
        "version": 1, "id": "french-alphabet-5x5", "rows": cfg["rows"], "cols": cfg["cols"],
        "board": prefix_keys(tz.keyfilter(b_keys.__contains__, cfg), "board"),
        "split_tree": node_to_edn(tree),
        "edges": [prefix_keys(e, "edge", ("orientation", "tab_dir")) for e in edges],
        "pieces": [piece_to_edn(p) for p in pieces],
        "letters": [letter_to_edn(i, s, by_id, src_icc) for i, s in enumerate(LETTER_SPECS, 1)],
    }, "puzzle", ("id",))

def draw_lines(img, items, width=3, dots=None):
    out = img.copy()
    draw = ImageDraw.Draw(out)
    for pts, col in items:
        draw.line([tuple(p) for p in pts], fill=col, width=width)
    for x, y in dots or ():
        draw.ellipse((x - 7, y - 7, x + 7, y + 7), fill=(255, 255, 0), outline=(0, 0, 0), width=2)
    return out

def tree_paths(node: dict) -> list:
    col = DEPTH_COLORS[node["depth"] % len(DEPTH_COLORS)]
    here = [(node["seam_points"], col)] if node["seam_points"] else []
    return here + [x for ch in node["children"] or () for x in tree_paths(ch)]

def save_exploded(img, pieces, out: Path) -> None:
    gap, (w, h) = 64, img.size
    canvas = Image.new("RGB", (w + gap * 6, h + gap * 6), (158, 111, 65))
    draw = ImageDraw.Draw(canvas)
    for p in pieces:
        x0, y0, x1, y1 = map(int, p["bbox"])
        mask = Image.new("L", (x1 - x0, y1 - y0), 0)
        ImageDraw.Draw(mask).polygon([(pt[0] - x0, pt[1] - y0) for pt in p["contour"]], fill=255)
        ox, oy = (p["col"] + 1) * gap, (p["row"] + 1) * gap
        canvas.paste(img.crop((x0, y0, x1, y1)), (x0 + ox, y0 + oy), mask)
        draw.text((p["centroid"][0] + ox, p["centroid"][1] + oy), p["label"], fill=0)
    canvas.resize((1200, 1200), Image.Resampling.LANCZOS).save(out)

def generate_verify_sheets(img, gb, tree, edges, pieces, vdir: Path, raw_img=None) -> None:
    vdir.mkdir(parents=True, exist_ok=True)
    dots = [xy for (r, c), xy in gb.items()
            if 0 < r < BOARD_CFG["rows"] and 0 < c < BOARD_CFG["cols"]]
    c_h, c_v = (0, 255, 255), (255, 0, 255)
    seams = [(e["points"], c_h if e["orientation"] == "horizontal" else c_v) for e in edges]
    draw_lines(img, seams, 4, dots).resize((1200, 1200)).save(vdir / "seams_overlay.png")
    draw_lines(img, tree_paths(tree), 5).resize((1200, 1200)).save(vdir / "split_tree_overlay.png")
    save_exploded(img, pieces, vdir / "exploded_25_pieces.png")
    qr = draw_lines(img, [(next(e["points"] for e in edges if e["id"] == "v-3-1"), c_v)], 4)
    vw_p = next(p for p in pieces if p["id"] == "p-4-1")
    ym = vw_p["sub_splits"][0]["split_y"]
    vw_l = [(vw_p["contour"] + [vw_p["contour"][0]], (0, 220, 255)), ([[300, ym], [940, ym]], (255, 40, 40))]
    panel = Image.new("RGB", (1220, 600), (30, 30, 30))
    panel.paste(qr.crop((560, 1150, 1160, 1750)).resize((600, 600)), (0, 0))
    panel.paste(draw_lines(img, vw_l, 4).crop((300, 1448, 940, 2048)).resize((600, 600)), (620, 0))
    panel.save(vdir / "closeup_QR_VW.png")
    if (q_cnt := next((p["contour"] for p in pieces if p["id"] == "p-3-1"), None)) is not None:
        save_qr_before_after(raw_img or img, img, q_cnt, vdir / "qr_inpaint_before_after.png")

def extract_board(board: Image.Image) -> tuple:
    rows, cols = BOARD_CFG["rows"], BOARD_CFG["cols"]
    work_rgb, scale = downsample_work_rgb(board)
    feats = compute_seam_cost_map(work_rgb)
    gw, gb = build_junction_grid(feats, rows, cols, scale)
    grouped = tz.groupby(lambda s: (s[0], s[1]), LETTER_SPECS)
    pl = tz.valmap(lambda rs: [r[2] for r in rs], grouped)
    def tracer(_e, _a, n0, n1):
        return trace_seam_edge(feats["cost_map"], gw[n0], gw[n1], gb[n0], gb[n1], scale)
    ctx = {"rows": rows, "cols": cols, "gb": gb, "edges": {}, "piece_letters": pl,
           "vw_ratio": BOARD_CFG["vw_cell_ratio"], "trace_fn": tracer}
    tree, pieces = divide_region(0, rows, 0, cols, 0, "root", ctx)
    edges = sorted(ctx["edges"].values(), key=lambda e: (e["orientation"][0], e["row"], e["col"]))
    return gb, tree, edges, sorted(pieces, key=lambda p: (p["row"], p["col"]))

def run_pipeline(args: argparse.Namespace) -> dict[str, Any]:
    raw, src_icc, srgb_icc = decode_heic_srgb(Path(args.input))
    board = prepare_board_image(raw, BOARD_CFG)
    gb, tree, edges, pieces = extract_board(board)
    rep = validate_extraction(pieces, edges, BOARD_CFG)
    if not rep["valid"]:
        raise RuntimeError(f"Extraction validation failed: {rep['errors']}")
    q_cnt = next((p["contour"] for p in pieces if p["id"] == "p-3-1"), None)
    export_board = restore_qr_tear(board, q_cnt) if q_cnt else board
    export_board = restore_lowercase_j(export_board)
    for out_p in (args.out_webp, args.out_edn):
        Path(out_p).parent.mkdir(parents=True, exist_ok=True)
    export_board.save(args.out_webp, format="WEBP", quality=92, method=6, icc_profile=srgb_icc)
    man = build_manifest(tree, edges, pieces, BOARD_CFG, src_icc)
    Path(args.out_edn).write_text(edn_str(man) + "\n", encoding="utf-8")
    if args.verify_dir:
        generate_verify_sheets(export_board, gb, tree, edges, pieces, Path(args.verify_dir), board)
    return rep

def main(argv: list[str] | None = None) -> None:
    ap = argparse.ArgumentParser(description="Extract alphabet puzzle seams.")
    ap.add_argument("--input", default=os.environ.get("ALPHABET_PUZZLE_INPUT", DEFAULT_INPUT))
    for flag in ("--out-webp", "--out-edn"):
        ap.add_argument(flag, required=True)
    ap.add_argument("--verify-dir", default=None)
    rep = run_pipeline(ap.parse_args(argv))
    print(f"EXTRACTION OK: valid={rep['valid']} "
          f"area_err={rep['area_err']:.6f} max_ovlp={rep['max_ovlp']:.6f}")

if __name__ == "__main__":
    main()
