"""Deterministic museum-grade restoration of the torn Q/R cardboard region."""

from __future__ import annotations

from pathlib import Path

import cv2
import numpy as np
from PIL import Image, ImageDraw
from scipy import ndimage as ndi

ROI = (588, 1340, 960, 1620)
TAB_SEED = (880, 1440)
GRAIN_BOX = (645, 1345, 705, 1415)


def piece_inner_mask(shape: tuple[int, int], contour: list) -> np.ndarray:
    mask = np.zeros(shape, dtype=np.uint8)
    pts = np.round(np.asarray(contour, dtype=np.float64)).astype(np.int32)
    cv2.fillPoly(mask, [pts], 255)
    kern = cv2.getStructuringElement(cv2.MORPH_CROSS, (3, 3))
    return cv2.erode(mask, kern) > 0


def build_art_protect(lab: np.ndarray, xx: np.ndarray, yy: np.ndarray,
                      cc: np.ndarray) -> np.ndarray:
    lum, a_ch, b_ch = lab[..., 0], lab[..., 1], lab[..., 2]
    q_ink = a_ch > 142
    bollard = ((b_ch < 126) & (lum < 175)) | ((xx < 676) & (yy < 1538)
                                              & (lum < 165))
    crane = (yy < 1444) & (xx < 796) & ((b_ch > 150) | (lum < 168)
                                        | (b_ch < 130))
    stone = (yy > 1550) & (xx >= 722) & ((b_ch - a_ch) < 6.8)
    return (q_ink | bollard | crane | stone) & (~cc)


def seed_cardboard_core(lab: np.ndarray, rq: np.ndarray,
                        xx: np.ndarray, yy: np.ndarray) -> tuple:
    lum, a_ch, b_ch = lab[..., 0], lab[..., 1], lab[..., 2]
    kraft = (rq & (lum < 202) & (lum > 45) & ((b_ch - a_ch) >= 7.5)
             & (b_ch >= 133) & (b_ch <= 156) & (a_ch >= 120) & (a_ch <= 136))
    if int((kraft & (xx >= 814)).sum()) < 500 or float(lum[rq].std()) < 1.0:
        empty = np.zeros(rq.shape, dtype=bool)
        return empty, empty
    tab = (rq & (xx >= 814) & (yy >= 1392) & (yy <= 1536)
           & (lum < 208) & (a_ch <= 142))
    _, lbls = cv2.connectedComponents((kraft | tab).astype(np.uint8), 8)
    sid = int(lbls[TAB_SEED[1] - ROI[1], TAB_SEED[0] - ROI[0]])
    if sid == 0:
        return np.zeros(rq.shape, dtype=bool), tab
    k7 = cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (7, 7))
    closed = cv2.morphologyEx(
        (lbls == sid).astype(np.uint8), cv2.MORPH_CLOSE, k7)
    return ndi.binary_fill_holes(closed > 0), tab


def build_tip_masks(lab: np.ndarray, rq: np.ndarray,
                    xx: np.ndarray, yy: np.ndarray) -> tuple:
    lum, a_ch, b_ch = lab[..., 0], lab[..., 1], lab[..., 2]
    tip_r = (rq & (xx >= 630) & (xx <= 656) & (yy >= 1508) & (yy <= 1538)
             & (a_ch < 138) & (lum > 160) & (b_ch > 128))
    diag = yy >= 1535.0 - 0.55 * (xx - 602.0)
    tip_l = (rq & (xx >= 592) & (xx <= 629) & (yy >= 1518) & (yy <= 1552)
             & diag & (a_ch <= 135) & (lum >= 170))
    return tip_r, tip_l


def build_tear_mask(roi: np.ndarray, rq: np.ndarray,
                    xx: np.ndarray, yy: np.ndarray) -> np.ndarray:
    lab = cv2.cvtColor(roi, cv2.COLOR_RGB2LAB).astype(np.float32)
    cc, tab = seed_cardboard_core(lab, rq, xx, yy)
    if not cc.any():
        return np.zeros(rq.shape, dtype=bool)
    lum, a_ch, b_ch = lab[..., 0], lab[..., 1], lab[..., 2]
    k7 = cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (7, 7))
    k13 = cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (13, 13))
    prot = build_art_protect(lab, xx, yy, cc)
    dil = (cv2.dilate(cc.astype(np.uint8), k7) > 0) & rq & (~prot)
    peel = ((lum > 202) & (np.abs(a_ch - 129) < 8) & (b_ch < 144)
            & (yy >= 1455) & (yy <= 1572))
    near_p = (cv2.dilate(dil.astype(np.uint8), k13) > 0) & peel & rq & (~prot)
    tip_r, tip_l = build_tip_masks(lab, rq, xx, yy)
    raw_m = ndi.binary_fill_holes(dil | near_p | tip_r | tab) & rq & (~prot)
    _, tlbl = cv2.connectedComponents(raw_m.astype(np.uint8), 8)
    tid = int(tlbl[TAB_SEED[1] - ROI[1], TAB_SEED[0] - ROI[0]])
    main = ndi.binary_fill_holes(tlbl == tid) & rq if tid else np.zeros_like(rq)
    return (main | (tip_l & (~prot))) if tid else main


def fit_cream_plane(roi: np.ndarray, tear_mask: np.ndarray) -> np.ndarray:
    h, w = roi.shape[:2]
    lab = cv2.cvtColor(roi, cv2.COLOR_RGB2LAB).astype(np.float32)
    lum, a_ch, b_ch = lab[..., 0], lab[..., 1], lab[..., 2]
    k11 = cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (11, 11))
    ok = ((lum > 202) & (lum < 224) & (np.abs(a_ch - 131) < 4)
          & (np.abs(b_ch - 140) < 4)
          & (cv2.dilate(tear_mask.astype(np.uint8), k11) == 0))
    cy, cx = np.where(ok)
    if len(cx) < 20:
        return np.full((h, w, 3), 205.0, dtype=np.float32)
    yy, xx = np.mgrid[0:h, 0:w]
    xf = np.column_stack([np.ones_like(cx), cx / float(w), cy / float(h)])
    xa = np.column_stack([np.ones(h * w), xx.ravel() / w, yy.ravel() / h])
    out = np.zeros((h, w, 3), dtype=np.float32)
    for ch in range(3):
        coef = np.linalg.lstsq(xf, roi[cy, cx, ch].astype(np.float32), None)[0]
        out[..., ch] = (xa @ coef).reshape(h, w)
    return out


def tile_paper_grain(roi: np.ndarray) -> np.ndarray:
    h, w = roi.shape[:2]
    gx0, gy0 = GRAIN_BOX[0] - ROI[0], GRAIN_BOX[1] - ROI[1]
    gx1, gy1 = GRAIN_BOX[2] - ROI[0], GRAIN_BOX[3] - ROI[1]
    src = roi[gy0:gy1, gx0:gx1].astype(np.float32)
    hp = src - cv2.GaussianBlur(src, (0, 0), 3.0)
    mir = np.concatenate([hp, hp[:, ::-1]], axis=1)
    mir = np.concatenate([mir, mir[::-1, :]], axis=0)
    reps = (h // mir.shape[0] + 2, w // mir.shape[1] + 2, 1)
    return np.tile(mir, reps)[:h, :w]


def mirror_idx(k: int, n: int) -> int:
    if n <= 1:
        return 0
    p = 2 * (n - 1)
    m = k % p
    return m if m < n else p - m


def find_stone_slab(intact: np.ndarray, col: int, width: int) -> tuple:
    ys = np.where(intact[:, col])[0]
    if len(ys) >= 6:
        return ys, col
    for dc in range(1, 60):
        for sgn in (1, -1):
            c2 = col + sgn * dc
            if 0 <= c2 < width:
                cand = np.where(intact[:, c2])[0]
                if len(cand) >= 6:
                    c3 = min(max(c2 + sgn * mirror_idx(dc, 15), 0), width - 1)
                    alt = np.where(intact[:, c3])[0]
                    return (alt, c3) if len(alt) >= 6 else (cand, c2)
    return ys, col


def shade_stone_pixel(px: np.ndarray, d_top: float) -> np.ndarray:
    edge = float(np.exp(-0.5 * ((d_top - 0.8) / 1.1) ** 2))
    rim = float(np.exp(-0.5 * ((d_top - 3.8) / 1.8) ** 2))
    dark = px * 0.86 + np.array([148.0, 130.0, 122.0], np.float32) * 0.14
    out = px * (1.0 - edge) + dark * edge
    return np.clip(out + rim * (0.04 * out + 3.5), 0.0, 255.0)


def fill_stone_col(roi: np.ndarray, restored: np.ndarray,
                   ys: np.ndarray, intact: np.ndarray,
                   col: int, y_cope: np.ndarray) -> None:
    ok_ys, ref_c = find_stone_slab(intact, col, roi.shape[1])
    if len(ok_ys) == 0:
        return
    slab = ok_ys[min(3, len(ok_ys) - 1) : min(len(ok_ys), 24)]
    y_bot = int(ys.max())
    for yi in ys:
        ref_y = int(slab[mirror_idx(y_bot - yi, len(slab))])
        px = roi[ref_y, ref_c].astype(np.float32)
        d_top = float(yi) - float(y_cope[yi, col] - ROI[1])
        restored[yi, col] = shade_stone_pixel(px, d_top)


def fill_stone_pier(roi: np.ndarray, restored: np.ndarray,
                    stone_zone: np.ndarray, rq: np.ndarray,
                    xx: np.ndarray, yy: np.ndarray,
                    y_cope: np.ndarray) -> None:
    lab = cv2.cvtColor(roi, cv2.COLOR_RGB2LAB).astype(np.float32)
    intact = ((~stone_zone) & rq & (xx >= 728) & (xx <= 818)
              & (yy >= 1554) & (yy <= 1596)
              & (lab[..., 0] >= 110) & (lab[..., 0] <= 198)
              & (lab[..., 2] >= 132) & ((lab[..., 2] - lab[..., 1]) < 9.0))
    for x_abs in range(696, 829):
        col = x_abs - ROI[0]
        ys = np.where(stone_zone[:, col])[0]
        if len(ys) > 0:
            fill_stone_col(roi, restored, ys, intact, col, y_cope)
    sm = cv2.GaussianBlur(restored, (0, 0), 0.85)
    restored[stone_zone] = 0.65 * restored[stone_zone] + 0.35 * sm[stone_zone]


def anchor_ring_color(x_a: int, y_a: int, cream_px: np.ndarray,
                      is_stone: bool) -> np.ndarray:
    harbor = np.array([175.0, 190.0, 195.0], dtype=np.float32)
    deck = np.array([211.0, 196.0, 179.0], dtype=np.float32)
    if x_a >= 790:
        return cream_px
    if y_a < 1455 and x_a >= 735:
        t = float(np.clip((x_a - 735.0) / 55.0, 0.0, 1.0))
        return (1.0 - t) * deck + t * cream_px
    if is_stone or (y_a >= 1532 and x_a >= 705):
        t = float(np.clip((x_a - 715.0) / 75.0, 0.0, 1.0))
        return (1.0 - t) * deck + t * cream_px
    t = float(np.clip((x_a - 634.0) / 28.0, 0.0, 1.0))
    return (1.0 - t) * cream_px + t * harbor


def condition_paper_boundary(roi: np.ndarray, restored: np.ndarray,
                             paper_zone: np.ndarray, stone_zone: np.ndarray,
                             cream: np.ndarray, xx: np.ndarray,
                             yy: np.ndarray) -> np.ndarray:
    lab = cv2.cvtColor(roi, cv2.COLOR_RGB2LAB).astype(np.float32)
    k5 = cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (5, 5))
    ring = (cv2.dilate(paper_zone.astype(np.uint8), k5) > 0) & (~paper_zone)
    b_init = restored.copy()
    for ri, ci in zip(*np.where(ring)):
        x_a, y_a = int(xx[ri, ci]), int(yy[ri, ci])
        is_s = bool(stone_zone[ri, ci])
        needs = (x_a >= 790 or (y_a < 1455 and x_a >= 735) or is_s
                 or y_a >= 1530 or lab[ri, ci, 0] < 162 or lab[ri, ci, 1] > 140)
        if needs:
            b_init[ri, ci] = anchor_ring_color(x_a, y_a, cream[ri, ci], is_s)
    return b_init


def solve_harmonic_paper(b_init: np.ndarray, paper_zone: np.ndarray,
                         cream: np.ndarray, xx: np.ndarray,
                         yy: np.ndarray, iters: int = 240) -> np.ndarray:
    u = b_init.copy()
    u[paper_zone] = cream[paper_zone]
    rbs = (paper_zone & (((yy + xx) & 1) == 0),
           paper_zone & (((yy + xx) & 1) == 1))
    omega = 1.88
    for _ in range(iters):
        for rb in rbs:
            nb = 0.25 * (np.roll(u, 1, 0) + np.roll(u, -1, 0)
                         + np.roll(u, 1, 1) + np.roll(u, -1, 1))
            u[rb] = (1.0 - omega) * u[rb] + omega * nb[rb]
    return u


def blend_restored_roi(roi: np.ndarray, restored: np.ndarray,
                       mask: np.ndarray, rq: np.ndarray) -> np.ndarray:
    k3 = cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (3, 3))
    lab_a = cv2.cvtColor(roi, cv2.COLOR_RGB2LAB)[..., 1]
    keep_q = (lab_a <= 142).astype(np.float32)
    alpha = cv2.GaussianBlur(mask.astype(np.float32), (0, 0), 1.0)
    alpha = np.clip(alpha * 1.5, 0.0, 1.0) * rq.astype(np.float32)
    alpha[cv2.erode(mask.astype(np.uint8), k3) > 0] = 1.0
    a3 = (alpha * keep_q)[..., None]
    out = roi.astype(np.float32) * (1.0 - a3) + restored * a3
    return np.clip(out, 0.0, 255.0).astype(np.uint8)


def compose_coping_blend(roi_f: np.ndarray, paper_buf: np.ndarray,
                         stone_buf: np.ndarray, paper_ext: np.ndarray,
                         stone_ext: np.ndarray, yy: np.ndarray,
                         y_cope: np.ndarray) -> np.ndarray:
    base = np.where(paper_ext[..., None], paper_buf, roi_f)
    t = np.clip((yy - (y_cope - 1.5)) / 3.0, 0.0, 1.0).astype(np.float32)
    w_s = (t * t * (3.0 - 2.0 * t))[..., None]
    mixed = (1.0 - w_s) * base + w_s * stone_buf
    return np.where(stone_ext[..., None], mixed, base)


def restore_roi_zones(roi: np.ndarray, tear: np.ndarray, rq: np.ndarray,
                      xx: np.ndarray, yy: np.ndarray) -> np.ndarray:
    y_cope = 1545.0 - 0.093 * (xx - 720.0)
    k7 = cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (7, 7))
    s_dil = cv2.dilate((tear & (yy >= y_cope)).astype(np.uint8), k7) > 0
    in_s = rq & (xx >= 696) & (xx <= 828)
    s_hi = tear & (yy >= y_cope - 3.5) & (yy < y_cope)
    s_ext = (s_hi | ((tear | s_dil) & (yy >= y_cope))) & in_s
    p_ext = tear & ((yy <= y_cope + 3.5) | (~in_s))
    roi_f = roi.astype(np.float32)
    s_buf = roi_f.copy()
    fill_stone_pier(roi, s_buf, s_ext, rq, xx, yy, y_cope)
    cream = fit_cream_plane(roi, tear)
    b_init = condition_paper_boundary(roi, s_buf, p_ext, s_ext & (~p_ext),
                                      cream, xx, yy)
    u = solve_harmonic_paper(b_init, p_ext, cream, xx, yy)
    p_buf = np.clip(u + 1.15 * tile_paper_grain(roi), 0.0, 255.0)
    out = compose_coping_blend(roi_f, p_buf, s_buf, p_ext, s_ext, yy, y_cope)
    return blend_restored_roi(roi, out, tear | s_ext, rq)


def restore_qr_tear(board: Image.Image, q_contour: list) -> Image.Image:
    """Restore torn kraft cardboard inside Q (3,1); no-op if no tear."""
    if board.size != (2048, 2048) or not q_contour or len(q_contour) < 3:
        return board.copy()
    arr = np.asarray(board.convert("RGB")).copy()
    rx0, ry0, rx1, ry1 = ROI
    roi = arr[ry0:ry1, rx0:rx1]
    rq = piece_inner_mask((2048, 2048), q_contour)[ry0:ry1, rx0:rx1]
    yy, xx = np.mgrid[ry0:ry1, rx0:rx1]
    tear = build_tear_mask(roi, rq, xx, yy)
    if int(tear.sum()) < 2000:
        return board.copy()
    arr[ry0:ry1, rx0:rx1] = restore_roi_zones(roi, tear, rq, xx, yy)
    return Image.fromarray(arr, mode="RGB")


def save_qr_before_after(raw_board: Image.Image, restored_board: Image.Image,
                         q_contour: list, out_path: Path) -> None:
    """Save 2x zoomed side-by-side BEFORE vs AFTER Q/R restoration PNG."""
    box = (590, 1330, 970, 1630)
    tw, th, hdr, gap = 760, 600, 36, 16
    res = Image.Resampling.LANCZOS
    left = raw_board.crop(box).resize((tw, th), res)
    right = restored_board.crop(box).resize((tw, th), res)
    panel = Image.new("RGB", (tw * 2 + gap, th + hdr), (28, 28, 32))
    panel.paste(left, (0, hdr))
    panel.paste(right, (tw + gap, hdr))
    draw = ImageDraw.Draw(panel)
    n_pts = len(q_contour) if q_contour else 0
    draw.text((14, 10), "BEFORE (raw IMG_2934.HEIC - Q/R tear)",
              fill=(255, 220, 140))
    draw.text((tw + gap + 14, 10),
              f"AFTER (restored Q/R inside p-3-1, {n_pts} pts)",
              fill=(150, 255, 170))
    Path(out_path).parent.mkdir(parents=True, exist_ok=True)
    panel.save(out_path)
