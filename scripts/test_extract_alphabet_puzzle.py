"""Hypothesis PBT and extracted-artifact tests for extract_alphabet_puzzle."""

from __future__ import annotations

import json
import math
import os
import subprocess
import sys
from pathlib import Path
from typing import Any

import cv2
import numpy as np
import pytest
from hypothesis import example, given, settings, strategies as st
from PIL import Image
from shapely.geometry import Polygon

REPO_ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(REPO_ROOT / "scripts"))
import extract_alphabet_puzzle as ex  # noqa: E402
import inpaint_board as inp  # noqa: E402

WEBP_PATH = REPO_ROOT / "docs/assets/puzzles/alphabet-board.webp"
EDN_PATH = REPO_ROOT / "docs/assets/puzzles/alphabet-puzzle.edn"
VERIFY_DIR = Path(os.environ.get(
    "ALPHABET_PUZZLE_VERIFY_DIR", f"{ex.SCRATCH}/alphabet_puzzle_verify",
))


def signed_area_ydown(pts: list[list[float]]) -> float:
    n = len(pts)
    return 0.5 * sum(
        pts[i][0] * pts[(i + 1) % n][1] - pts[(i + 1) % n][0] * pts[i][1]
        for i in range(n)
    )


def make_synthetic_ctx(rows: int, cols: int, size: float, seed: int) -> dict:
    rng = np.random.default_rng(seed)
    cw, ch = size / cols, size / rows
    gb = {
        (r, c): (round(c * cw, 2), round(r * ch, 2))
        for r in range(rows + 1) for c in range(cols + 1)
    }
    calls: list[str] = []

    def tracer(eid: str, axis: str, n0: tuple, n1: tuple) -> list[list[float]]:
        calls.append(eid)
        p0, p1 = gb[n0], gb[n1]
        sign = 1.0 if rng.random() > 0.5 else -1.0
        amp = 0.14 * min(cw, ch) * sign
        return synth_tab_curve(p0, p1, axis, amp)

    return {
        "rows": rows, "cols": cols, "gb": gb, "edges": {}, "calls": calls,
        "piece_letters": {}, "vw_ratio": 0.491, "trace_fn": tracer,
    }


def synth_tab_curve(p0: tuple, p1: tuple, axis: str, amp: float) -> list:
    ts = [0.0, 0.35, 0.40, 0.45, 0.55, 0.60, 0.65, 1.0]
    vs = [0.0, 0.0, 0.4, 1.0, 1.0, 0.4, 0.0, 0.0]
    dx, dy = p1[0] - p0[0], p1[1] - p0[1]
    slen = max(1e-6, math.hypot(dx, dy))
    nx, ny = -dy / slen, dx / slen
    pts = [
        [round(p0[0] + dx * t + nx * amp * v, 2),
         round(p0[1] + dy * t + ny * amp * v, 2)]
        for t, v in zip(ts, vs)
    ]
    pts[0], pts[-1] = [p0[0], p0[1]], [p1[0], p1[1]]
    return pts


def walk_tree(node: dict) -> tuple[list[dict], list[dict]]:
    if node["axis"] == "leaf":
        return [node], []
    leaves, internals = [], [node]
    for ch in node["children"]:
        cl, ci = walk_tree(ch)
        leaves.extend(cl)
        internals.extend(ci)
    return leaves, internals


def paint_segment(grid: np.ndarray, p0: tuple, p1: tuple, val: float) -> None:
    steps = max(2, int(math.hypot(p1[0] - p0[0], p1[1] - p0[1]) * 3))
    h, w = grid.shape
    for i in range(steps + 1):
        t = i / steps
        x = int(round(p0[0] + (p1[0] - p0[0]) * t))
        y = int(round(p0[1] + (p1[1] - p0[1]) * t))
        if 0 <= y < h and 0 <= x < w:
            ys = slice(max(0, y - 1), min(h, y + 2))
            xs = slice(max(0, x - 1), min(w, x + 2))
            grid[ys, xs] = val


def make_mushroom_cost_map(side: float, offset: float) -> tuple:
    grid = np.full((120, 160), 0.98, dtype=np.float64)
    y0, x0, x1 = 60.0, 20.0, 140.0
    L = x1 - x0
    xc = x0 + offset * L
    pts = [
        (x0, y0), (xc - 0.08 * L, y0), (xc - 0.06 * L, y0 + side * 0.08 * L),
        (xc - 0.14 * L, y0 + side * 0.16 * L),
        (xc - 0.10 * L, y0 + side * 0.23 * L),
        (xc + 0.10 * L, y0 + side * 0.23 * L),
        (xc + 0.14 * L, y0 + side * 0.16 * L),
        (xc + 0.06 * L, y0 + side * 0.08 * L),
        (xc + 0.08 * L, y0), (x1, y0),
    ]
    for i in range(len(pts) - 1):
        paint_segment(grid, pts[i], pts[i + 1], 0.02)
    return grid, (x0, y0), (x1, y0)


def read_edn_via_bb() -> dict[str, Any]:
    expr = (
        "(require '[clojure.edn :as edn] '[cheshire.core :as json]) "
        f'(-> "{EDN_PATH}" slurp edn/read-string json/generate-string println)'
    )
    return json.loads(subprocess.check_output(["bb", "-e", expr], text=True))


@settings(max_examples=25, deadline=None)
@given(rows=st.integers(1, 6), cols=st.integers(1, 6))
def test_pbt_bsp_partition_soundness(rows: int, cols: int) -> None:
    ctx = make_synthetic_ctx(rows, cols, 600.0, seed=rows * 17 + cols)
    tree, pieces = ex.divide_region(0, rows, 0, cols, 0, "root", ctx)
    leaves, internals = walk_tree(tree)
    assert len(leaves) == rows * cols
    assert len(internals) == rows * cols - 1
    assert len(pieces) == rows * cols
    coords = {(p["row"], p["col"]) for p in pieces}
    assert coords == {(r, c) for r in range(rows) for c in range(cols)}
    for node in internals:
        r0, r1, c0, c1 = node["bounds"]
        b0, b1 = node["children"][0]["bounds"], node["children"][1]["bounds"]
        if node["axis"] == "horizontal":
            assert b0 == [r0, node["cut_index"], c0, c1]
            assert b1 == [node["cut_index"], r1, c0, c1]
        else:
            assert b0 == [r0, r1, c0, node["cut_index"]]
            assert b1 == [r0, r1, node["cut_index"], c1]


@settings(max_examples=25, deadline=None)
@given(rows=st.integers(1, 6), cols=st.integers(1, 6))
def test_pbt_bsp_traces_each_seam_once(rows: int, cols: int) -> None:
    ctx = make_synthetic_ctx(rows, cols, 600.0, seed=rows * 31 + cols)
    ex.divide_region(0, rows, 0, cols, 0, "root", ctx)
    expected = (rows - 1) * cols + rows * (cols - 1)
    assert len(ctx["edges"]) == expected
    assert len(ctx["calls"]) == expected
    assert len(set(ctx["calls"])) == expected
    for e in ctx["edges"].values():
        r, c = e["row"], e["col"]
        n0 = (r + 1, c) if e["orientation"] == "horizontal" else (r, c + 1)
        n1 = (r + 1, c + 1)
        assert e["points"][0] == list(ctx["gb"][n0])
        assert e["points"][-1] == list(ctx["gb"][n1])


@settings(max_examples=20, deadline=None)
@given(
    rows=st.integers(2, 5), cols=st.integers(2, 5), seed=st.integers(0, 9999),
)
def test_pbt_area_conservation_and_zero_overlap(
    rows: int, cols: int, seed: int,
) -> None:
    size = 600.0
    ctx = make_synthetic_ctx(rows, cols, size, seed)
    _, pieces = ex.divide_region(0, rows, 0, cols, 0, "root", ctx)
    polys = [Polygon(p["contour"]) for p in pieces]
    assert all(g.is_valid for g in polys)
    assert all(signed_area_ydown(p["contour"]) > 0.0 for p in pieces)
    assert all(p["contour"][0] != p["contour"][-1] for p in pieces)
    area_err = abs(sum(g.area for g in polys) - size * size) / (size * size)
    assert area_err < 1e-6
    for i in range(len(polys)):
        for j in range(i + 1, len(polys)):
            assert polys[i].intersection(polys[j]).area < 1e-6


@settings(max_examples=15, deadline=None)
@given(side=st.sampled_from([-1.0, 1.0]), offset=st.floats(0.36, 0.64))
def test_pbt_dijkstra_non_monotonic_mushroom(
    side: float, offset: float,
) -> None:
    grid, p0, p1 = make_mushroom_cost_map(side, offset)
    pts = ex.trace_seam_edge(grid, p0, p1, p0, p1, scale=1.0, eps=1.0)
    assert pts[0] == [p0[0], p0[1]]
    assert pts[-1] == [p1[0], p1[1]]
    exp_dir = "down" if side > 0 else "up"
    assert ex.infer_tab_dir(pts, "horizontal") == exp_dir
    max_dev = max(abs(p[1] - p0[1]) for p in pts)
    assert max_dev >= 0.18 * (p1[0] - p0[0])


@settings(max_examples=40, deadline=None)
@given(
    word=st.text(min_size=1, max_size=20),
    num=st.one_of(
        st.floats(-1e4, 1e4, allow_nan=False, allow_infinity=False),
        st.floats(-0.0049, 0.0, allow_nan=False, allow_infinity=False),
    ),
    flag=st.booleans(),
)
def test_pbt_edn_determinism_and_delimiters(
    word: str, num: float, flag: bool,
) -> None:
    payload = {
        ex.Kw("a/word"): word,
        ex.Kw("a/num"): num,
        ex.Kw("a/flag"): flag,
        ex.Kw("a/empty"): None,
        ex.Kw("a/vec"): [1, 2, ex.Kw("k")],
    }
    s1, s2 = ex.edn_str(payload), ex.edn_str(payload)
    assert s1 == s2
    assert s1.startswith("{") and s1.endswith("}")
    assert ":a/empty nil" in s1
    assert (":a/flag true" if flag else ":a/flag false") in s1
    assert ":a/vec [1 2 :k]" in s1
    assert all(ex.edn_str(x) == "0" for x in (-0.0, -0.001, -0.004, 0.0))
    num_s = ex.edn_str(num)
    assert num_s not in ("", "-", "-0") and math.isfinite(float(num_s))


def test_artifact_webp_srgb_and_size() -> None:
    assert WEBP_PATH.exists(), f"Missing {WEBP_PATH}"
    img = Image.open(WEBP_PATH)
    assert img.size == (2048, 2048)
    assert img.mode == "RGB"
    assert img.info.get("icc_profile"), "Expected embedded sRGB ICC profile"
    arr = np.asarray(img, dtype=np.float64)
    assert arr.std() > 30.0
    assert 150.0 < float(np.median(arr)) < 225.0


BB_AUDIO_CHECK = """
(require (quote [clojure.edn :as edn]))
(let [m (edn/read-string (slurp "{edn}"))
      pack (edn/read-string (slurp "{pack}"))
      les (some #(when (= "lesson-fr-alphabet" (:lesson/id %)) %)
                (:lessons pack))
      valid (set (map :exercise/id (:exercise-refs les)))
      aids (set (map :letter/audio-id (:puzzle/letters m)))]
  (assert (= 1 (:puzzle/version m)))
  (assert (= :french-alphabet-5x5 (:puzzle/id m)))
  (assert (= 25 (count (:puzzle/pieces m))))
  (assert (= 26 (count (:puzzle/letters m))))
  (assert (= 40 (count (:puzzle/edges m))))
  (assert (= 26 (count aids)))
  (assert (empty? (remove valid aids)))
  (println "BB_OK"))
"""


def test_artifact_edn_parses_in_babashka_and_matches_audio() -> None:
    assert EDN_PATH.exists(), f"Missing {EDN_PATH}"
    pack = REPO_ROOT / "docs/packs/french-foundations.edn"
    expr = BB_AUDIO_CHECK.format(edn=EDN_PATH, pack=pack)
    res = subprocess.run(
        ["bb", "-e", expr], capture_output=True, text=True, check=True
    )
    assert "BB_OK" in res.stdout


def test_artifact_25_pieces_26_letters_vw_split() -> None:
    data = read_edn_via_bb()
    pieces, letters = data["puzzle/pieces"], data["puzzle/letters"]
    assert len(pieces) == 25 and len(letters) == 26
    p41 = next(p for p in pieces if p["piece/id"] == "p-4-1")
    assert p41["piece/letters"] == ["V", "W"]
    assert p41["piece/label"] == "V / W"
    subs = p41["piece/sub-splits"]
    assert len(subs) == 2
    assert 1840.0 <= subs[0]["sub/split-y"] <= 1852.0
    for lt in letters:
        assert (lt["letter/lower"] is None) == (lt["letter/id"] in ("V", "W"))
        hx = lt["letter/cursive-hex"]
        assert hx.startswith("#") and len(hx) == 7


def has_subseq(ring: list, seg: list) -> bool:
    dbl = ring + ring
    n = len(seg)
    return any(dbl[i : i + n] == seg for i in range(len(ring)))


def max_overlap(polys: list[Polygon]) -> float:
    pairs = (
        polys[i].intersection(polys[j]).area
        for i in range(len(polys)) for j in range(i + 1, len(polys))
    )
    return max(pairs, default=0.0)


def test_artifact_40_edges_and_shapely_validity() -> None:
    data = read_edn_via_bb()
    edges, pieces = data["puzzle/edges"], data["puzzle/pieces"]
    assert len(edges) == 40
    for e in edges:
        is_h = e["edge/orientation"] == "horizontal"
        tbl = ex.H_TRUTH if is_h else ex.V_TRUTH
        exp = ex.TAB_SYMS[tbl[e["edge/row"]][e["edge/col"]]]
        assert e["edge/tab-dir"] == exp
    polys = [Polygon(p["piece/contour"]) for p in pieces]
    assert all(g.is_valid for g in polys)
    assert all(signed_area_ydown(p["piece/contour"]) > 0.0 for p in pieces)
    assert all(p["piece/contour"][0] != p["piece/contour"][-1] for p in pieces)
    board_area = 2048.0 * 2048.0
    assert abs(sum(g.area for g in polys) - board_area) / board_area < 1e-3
    mean_a = board_area / 25.0
    assert all(0.75 * mean_a <= g.area <= 1.25 * mean_a for g in polys)
    assert max_overlap(polys) < 1e-3


def test_artifact_shared_edge_reversal() -> None:
    data = read_edn_via_bb()
    by_rc = {
        (p["piece/row"], p["piece/col"]): p["piece/contour"]
        for p in data["puzzle/pieces"]
    }
    for e in data["puzzle/edges"]:
        r, c, pts = e["edge/row"], e["edge/col"], e["edge/points"]
        rev = list(reversed(pts))
        if e["edge/orientation"] == "horizontal":
            assert has_subseq(by_rc[(r, c)], rev)
            assert has_subseq(by_rc[(r + 1, c)], pts)
        else:
            assert has_subseq(by_rc[(r, c)], pts)
            assert has_subseq(by_rc[(r, c + 1)], rev)


def test_verify_proof_sheets_generated() -> None:
    expected = (
        "seams_overlay.png", "split_tree_overlay.png",
        "exploded_25_pieces.png", "closeup_QR_VW.png",
        "qr_inpaint_before_after.png",
    )
    for name in expected:
        p = VERIFY_DIR / name
        assert p.exists(), f"Missing visual proof sheet {p}"
        img = Image.open(p)
        assert img.mode == "RGB"
        assert img.size[0] >= 600 and img.size[1] >= 600
        assert float(np.asarray(img, dtype=np.float64).std()) > 15.0


def paint_polyline(grid: np.ndarray, pts: list[tuple], val: float) -> None:
    for i in range(len(pts) - 1):
        paint_segment(grid, pts[i], pts[i + 1], val)


def make_shortcut_vs_curve_map(
    side: float, offset: float, c_curve: float,
) -> tuple:
    grid = np.full((120, 160), 0.98, dtype=np.float64)
    y0, x0, x1, L = 60.0, 20.0, 140.0, 120.0
    xc = x0 + offset * L
    sL = side * L
    short = [
        (x0, y0), (x0 + 0.55 * L, y0), (x0 + 0.65 * L, y0 + 0.18 * sL),
        (x0 + 0.78 * L, y0), (x1, y0),
    ]
    curve = [
        (x0, y0), (xc - 0.10 * L, y0), (xc - 0.08 * L, y0 + 0.10 * sL),
        (xc - 0.16 * L, y0 + 0.18 * sL), (xc - 0.12 * L, y0 + 0.26 * sL),
        (xc + 0.12 * L, y0 + 0.26 * sL), (xc + 0.16 * L, y0 + 0.18 * sL),
        (xc + 0.08 * L, y0 + 0.10 * sL), (xc + 0.10 * L, y0), (x1, y0),
    ]
    paint_polyline(grid, short, 1.15 * c_curve)
    paint_polyline(grid, curve, c_curve)
    return grid, (x0, y0), (x1, y0)


@settings(max_examples=12, deadline=None)
@given(
    side=st.sampled_from([-1.0, 1.0]),
    offset=st.floats(0.46, 0.54),
    c_curve=st.floats(0.09, 0.13),
)
def test_pbt_arc_len_normalized_curve_beats_noisy_shortcut(
    side: float, offset: float, c_curve: float,
) -> None:
    grid, p0, p1 = make_shortcut_vs_curve_map(side, offset, c_curve)
    pts = ex.trace_seam_edge(grid, p0, p1, p0, p1, scale=1.0, eps=1.0)
    assert pts[0] == [p0[0], p0[1]] and pts[-1] == [p1[0], p1[1]]
    exp_dir = "down" if side > 0 else "up"
    assert ex.infer_tab_dir(pts, "horizontal") == exp_dir
    max_dev = max(abs(p[1] - p0[1]) for p in pts)
    assert max_dev >= 0.23 * (p1[0] - p0[0])


@settings(max_examples=40, deadline=None)
@given(
    body=st.lists(
        st.tuples(
            st.floats(10.0, 90.0, allow_nan=False, allow_infinity=False),
            st.floats(10.0, 90.0, allow_nan=False, allow_infinity=False),
        ),
        min_size=0, max_size=10,
    ),
    scale=st.sampled_from([1.0, 2.0]), j0=st.booleans(), j1=st.booleans(),
)
def test_pbt_endpoint_jog_pruning_symmetry(
    body: list[tuple[float, float]], scale: float, j0: bool, j1: bool,
) -> None:
    pts = [[0.0, 0.0]] + ([[0.8 * scale, 0.5 * scale]] if j0 else [])
    pts += [[round(x, 2), round(y, 2)] for x, y in body]
    pts += ([[100.0 - 0.8 * scale, 100.0 - 0.5 * scale]] if j1 else [])
    pts.append([100.0, 100.0])
    lim = 1.5 * scale
    out = ex.prune_end_jogs(pts, lim)
    rev = ex.prune_end_jogs(list(reversed(pts)), lim)
    assert rev == list(reversed(out))
    assert out[0] == pts[0] and out[-1] == pts[-1]
    if len(pts) > 3 and j0:
        assert math.dist(out[0], out[1]) > lim
    if len(pts) > 3 and j1:
        assert math.dist(out[-1], out[-2]) > lim


def interior_angles_ydown(ring: list[list[float]]) -> list[float]:
    n, angs = len(ring), []
    for i in range(n):
        px, py = ring[(i - 1) % n]
        cx, cy = ring[i]
        nx, ny = ring[(i + 1) % n]
        ux, uy, vx, vy = px - cx, py - cy, nx - cx, ny - cy
        ang = math.degrees(math.atan2(vx * uy - vy * ux, ux * vx + uy * vy))
        angs.append(ang % 360.0)
    return angs


def test_artifact_miter_angles_and_bevel_inset() -> None:
    data = read_edn_via_bb()
    for p in data["puzzle/pieces"]:
        ring = p["piece/contour"]
        angs = interior_angles_ydown(ring)
        assert all(30.0 <= a <= 330.0 for a in angs), f"{p['piece/id']} sharp"
        inset = Polygon(ring).buffer(-2.0)
        assert inset.geom_type == "Polygon"
        assert inset.is_valid and not inset.is_empty


@settings(max_examples=12, deadline=None)
@given(
    size=st.sampled_from([(64, 64), (512, 512), (2048, 2048)]),
    rgb=st.one_of(
        st.tuples(
            st.integers(195, 250), st.integers(190, 250), st.integers(185, 250),
        ),
        st.tuples(
            st.integers(40, 190), st.integers(60, 210), st.integers(150, 255),
        ),
    ),
)
@example(size=(2048, 2048), rgb=(147, 163, 150))
def test_pbt_inpaint_noop_on_clean_and_non_2048(
    size: tuple[int, int], rgb: tuple[int, int, int],
) -> None:
    q_box = [[410, 1230], [930, 1230], [930, 1640], [410, 1640]]
    img = Image.new("RGB", size, rgb)
    out = inp.restore_qr_tear(img, q_box)
    assert out.size == size and out.mode == "RGB"
    diff = np.abs(np.asarray(out, np.int16) - np.asarray(img, np.int16))
    assert int(diff.max()) == 0


def test_inpaint_qr_containment_idempotence_and_cream() -> None:
    src = Path(os.environ.get("ALPHABET_PUZZLE_INPUT", ex.DEFAULT_INPUT))
    board = ex.prepare_board_image(ex.decode_heic_srgb(src)[0], ex.BOARD_CFG)
    pieces = read_edn_via_bb()["puzzle/pieces"]
    q_cnt = next(p["piece/contour"] for p in pieces if p["piece/id"] == "p-3-1")
    r1 = inp.restore_qr_tear(board, q_cnt)
    a0, a1 = np.asarray(board), np.asarray(r1)
    assert np.array_equal(a0, np.asarray(inp.restore_qr_tear(board, [])))
    assert np.array_equal(a1, np.asarray(inp.restore_qr_tear(board, q_cnt)))
    assert np.array_equal(a1, np.asarray(inp.restore_qr_tear(r1, q_cnt)))
    chg = np.any(a1 != a0, axis=2)
    q_poly = np.zeros((2048, 2048), dtype=np.uint8)
    cv2.fillPoly(q_poly, [np.round(q_cnt).astype(np.int32)], 1)
    assert int((chg & (q_poly == 0)).sum()) == 0
    assert int(chg[1345:1385, 810:826].sum()) == 0
    lab0, lab1 = (cv2.cvtColor(a, cv2.COLOR_RGB2LAB) for a in (a0, a1))
    assert int((chg & (lab0[..., 1] > 142)).sum()) == 0
    edges = (chg[:3], chg[-3:], chg[:, :3], chg[:, -3:])
    assert not any(s.any() for s in edges)
    assert lab0[1440, 880, 0] < 160 and lab1[1440, 880, 0] > 200
