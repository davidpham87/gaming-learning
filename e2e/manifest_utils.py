"""Pure EDN loading (via Babashka) and geometry/topology manifest validators."""

from __future__ import annotations

from functools import lru_cache
import json
import math
from pathlib import Path
import shutil
import subprocess
import unicodedata

BB_EDN_TO_JSON = (
    "(require '[clojure.edn :as edn] '[cheshire.core :as json])"
    "(println (json/generate-string"
    " (edn/read-string (slurp (first *command-line-args*)))))"
)

TAB_SIGN = {"down": 1.0, "up": -1.0, "left": 1.0, "right": -1.0}


def find_bb_binary() -> str:
    """Locate the Babashka binary on PATH or ~/.local/bin/bb."""
    found = shutil.which("bb")
    if found:
        return found
    fallback = Path.home() / ".local" / "bin" / "bb"
    if fallback.is_file():
        return str(fallback)
    raise FileNotFoundError("Babashka (bb) binary not found")


@lru_cache(maxsize=8)
def _load_edn_cached(resolved_path: str) -> dict:
    """Parse an EDN file to Python objects via Babashka clojure.edn."""
    bb_bin = find_bb_binary()
    proc = subprocess.run(
        [bb_bin, "-e", BB_EDN_TO_JSON, resolved_path],
        capture_output=True,
        text=True,
        check=False,
    )
    if proc.returncode != 0:
        raise RuntimeError(
            f"bb EDN parse failed ({proc.returncode}): {proc.stderr.strip()}"
        )
    return json.loads(proc.stdout)


def load_edn_manifest(path: str | Path) -> dict:
    """Load and cache an EDN manifest file using Babashka."""
    target = Path(path).resolve()
    if not target.is_file():
        raise FileNotFoundError(f"Manifest not found: {target}")
    return _load_edn_cached(str(target))


def strip_accents_lower(text: str) -> str:
    """Normalize French text to lowercase ASCII base characters."""
    decomposed = unicodedata.normalize("NFD", text.lower().strip())
    return "".join(
        ch for ch in decomposed if unicodedata.category(ch) != "Mn"
    )


def point_close(
    p1: list[float] | tuple[float, float],
    p2: list[float] | tuple[float, float],
    tol: float = 1.0,
) -> bool:
    """Return True iff two 2D points lie within Euclidean tolerance."""
    return math.hypot(p1[0] - p2[0], p1[1] - p2[1]) <= tol


def dedup_polyline(
    pts: list[list[float]], tol: float = 1e-6
) -> list[list[float]]:
    """Remove consecutive duplicate points from a polyline."""
    out: list[list[float]] = []
    for pt in pts:
        if not out or not point_close(out[-1], pt, tol):
            out.append(pt)
    return out


def normalize_ring(
    pts: list[list[float]], tol: float = 1e-6
) -> list[list[float]]:
    """Normalize a closed or open polygon ring without duplicate closing pt."""
    cleaned = dedup_polyline(pts, tol)
    if len(cleaned) > 1 and point_close(cleaned[0], cleaned[-1], tol):
        cleaned = cleaned[:-1]
    return cleaned


def signed_area(pts: list[list[float]]) -> float:
    """Compute signed shoelace area of a 2D polygon."""
    ring = normalize_ring(pts)
    n = len(ring)
    if n < 3:
        return 0.0
    total = 0.0
    for idx in range(n):
        x1, y1 = ring[idx]
        x2, y2 = ring[(idx + 1) % n]
        total += x1 * y2 - x2 * y1
    return 0.5 * total


def polygon_area(pts: list[list[float]]) -> float:
    """Compute unsigned shoelace area of a 2D polygon."""
    return abs(signed_area(pts))


def _matches_at(
    ring: list[list[float]],
    sub: list[list[float]],
    start: int,
    tol: float,
) -> bool:
    """Return True if cyclic ring starting at `start` matches `sub`."""
    n = len(ring)
    for offset, target in enumerate(sub):
        if not point_close(ring[(start + offset) % n], target, tol):
            return False
    return True


def ring_contains_polyline(
    contour: list[list[float]],
    polyline: list[list[float]],
    tol: float = 1.0,
) -> bool:
    """Return True if polyline appears consecutively in cyclic contour."""
    ring = normalize_ring(contour)
    sub = dedup_polyline(polyline)
    if not sub or len(sub) > len(ring):
        return False
    for idx in range(len(ring)):
        if point_close(ring[idx], sub[0], tol):
            if _matches_at(ring, sub, idx, tol):
                return True
    return False


def shared_edge_reversals_valid(
    contour_a: list[list[float]],
    contour_b: list[list[float]],
    edge_pts: list[list[float]],
    tol: float = 1.0,
) -> bool:
    """Check one contour traverses edge forward and the other reversed."""
    rev_pts = list(reversed(edge_pts))
    fwd_a = ring_contains_polyline(contour_a, edge_pts, tol)
    rev_b = ring_contains_polyline(contour_b, rev_pts, tol)
    if fwd_a and rev_b:
        return True
    rev_a = ring_contains_polyline(contour_a, rev_pts, tol)
    fwd_b = ring_contains_polyline(contour_b, edge_pts, tol)
    return rev_a and fwd_b


def signed_tab_protrusion(
    edge_pts: list[list[float]], tab_dir: str
) -> float:
    """Max signed perpendicular excursion along tab_dir in Y-down space."""
    if len(edge_pts) < 3:
        return 0.0
    x0, y0 = edge_pts[0]
    x1, y1 = edge_pts[-1]
    dx = x1 - x0
    dy = y1 - y0
    chord = math.hypot(dx, dy)
    if chord <= 1e-6:
        return 0.0
    sign = TAB_SIGN[tab_dir]
    dists = [
        sign * ((dx * (py - y0) - dy * (px - x0)) / chord)
        for px, py in edge_pts[1:-1]
    ]
    return max(dists) if dists else 0.0


def adjacent_pieces_for_edge(edge: dict) -> tuple[str, str]:
    """Return the two adjacent piece IDs sharing an internal edge."""
    row = int(edge["edge/row"])
    col = int(edge["edge/col"])
    if edge["edge/orientation"] == "horizontal":
        return f"p-{row}-{col}", f"p-{row + 1}-{col}"
    return f"p-{row}-{col}", f"p-{row}-{col + 1}"


def _expected_child_bounds(
    bounds: list[int], axis: str, cut: int
) -> set[tuple[int, int, int, int]] | None:
    """Compute the two expected child bound rectangles for a BSP split."""
    r0, r1, c0, c1 = bounds
    if axis == "horizontal" and r0 < cut < r1:
        return {(r0, cut, c0, c1), (cut, r1, c0, c1)}
    if axis == "vertical" and c0 < cut < c1:
        return {(r0, r1, c0, cut), (r0, r1, cut, c1)}
    return None


def _validate_leaf_node(node: dict, acc: dict) -> None:
    """Validate a single leaf node in the BSP split tree."""
    r0, r1, c0, c1 = node["node/bounds"]
    expected_pid = f"p-{r0}-{c0}"
    if (r1 - r0, c1 - c0) != (1, 1):
        acc["errors"].append(f"Leaf {node.get('node/id')} bad bounds")
    if node.get("node/cut-index") is not None:
        acc["errors"].append(f"Leaf {node.get('node/id')} has cut-index")
    if node.get("node/children") is not None:
        acc["errors"].append(f"Leaf {node.get('node/id')} has children")
    pid = node.get("node/piece-id")
    if pid != expected_pid:
        acc["errors"].append(f"Leaf piece-id {pid} != {expected_pid}")
    acc["leaf_ids"].add(pid)


def _validate_internal_node(node: dict, depth: int, acc: dict) -> None:
    """Validate an internal BSP split node and recurse into children."""
    axis = node.get("node/axis")
    cut = node.get("node/cut-index")
    expected = _expected_child_bounds(node["node/bounds"], axis, cut)
    children = node.get("node/children") or []
    seam = node.get("node/seam-points") or []
    if expected is None:
        acc["errors"].append(f"Invalid cut {axis}:{cut} on {node['node/id']}")
    if len(seam) < 2:
        acc["errors"].append(f"Empty seam-points on {node['node/id']}")
    if len(children) != 2:
        acc["errors"].append(f"Node {node['node/id']} needs 2 children")
        return
    actual = {tuple(ch["node/bounds"]) for ch in children}
    if expected is not None and actual != expected:
        acc["errors"].append(f"Bounds mismatch under {node['node/id']}")
    acc["internal_count"] += 1
    for child in children:
        _walk_split_node(child, depth + 1, acc)


def _walk_split_node(node: dict, expected_depth: int, acc: dict) -> None:
    """Recursively validate node depth, unique ID, and leaf/internal rules."""
    nid = node.get("node/id")
    if not isinstance(nid, str) or nid in acc["seen_ids"]:
        acc["errors"].append(f"Duplicate or invalid node/id: {nid}")
    acc["seen_ids"].add(nid)
    if node.get("node/depth") != expected_depth:
        acc["errors"].append(f"Depth mismatch on {nid}")
    axis = node.get("node/axis")
    if axis == "leaf":
        _validate_leaf_node(node, acc)
    elif axis in ("horizontal", "vertical"):
        _validate_internal_node(node, expected_depth, acc)
    else:
        acc["errors"].append(f"Unknown axis {axis} on {nid}")


def validate_split_tree(root: dict) -> dict:
    """Validate the full recursive Grid-BSP split tree."""
    acc: dict = {
        "internal_count": 0,
        "leaf_ids": set(),
        "seen_ids": set(),
        "errors": [],
    }
    if root.get("node/id") != "root":
        acc["errors"].append("Root node/id must be 'root'")
    if root.get("node/bounds") != [0, 5, 0, 5]:
        acc["errors"].append("Root node/bounds must be [0, 5, 0, 5]")
    _walk_split_node(root, 0, acc)
    return acc


def outer_borders_flush(
    pieces: list[dict], board_size: float = 2048.0, tol: float = 2.0
) -> list[str]:
    """Verify outer border pieces sit flush along board edges within tol."""
    errors: list[str] = []
    hi = board_size - tol
    for piece in pieces:
        pid = piece["piece/id"]
        row, col = int(piece["piece/row"]), int(piece["piece/col"])
        xs = [p[0] for p in piece["piece/contour"]]
        ys = [p[1] for p in piece["piece/contour"]]
        checks = [
            (row == 0 and min(ys) > tol, f"{pid} top {min(ys):.1f}"),
            (row == 4 and max(ys) < hi, f"{pid} bot {max(ys):.1f}"),
            (col == 0 and min(xs) > tol, f"{pid} left {min(xs):.1f}"),
            (col == 4 and max(xs) < hi, f"{pid} right {max(xs):.1f}"),
        ]
        errors.extend(msg for bad, msg in checks if bad)
    return errors


def assert_piece_record_valid(
    piece: dict,
    expected_letters: tuple[str, ...],
    expected_label: str,
    board_size: float,
    nominal_area: float,
) -> tuple[float, float]:
    """Validate one manifest piece and return (area, signed_contour_area)."""
    x0, y0, x1, y1 = piece["piece/bbox"]
    cx, cy = piece["piece/centroid"]
    assert 0.0 <= x0 < x1 <= board_size and 0.0 <= y0 < y1 <= board_size
    assert x0 <= cx <= x1 and y0 <= cy <= y1
    assert tuple(piece["piece/letters"]) == expected_letters
    assert piece["piece/label"] == expected_label
    assert set(piece["piece/edges"]) == {"top", "right", "bottom", "left"}
    area = float(piece["piece/area"])
    assert 0.75 * nominal_area <= area <= 1.25 * nominal_area
    s_area = signed_area(piece["piece/contour"])
    assert abs(abs(s_area) - area) / area < 0.005
    return area, s_area


def assert_letter_record_valid(
    item: dict, spec: dict, board_size: float
) -> str:
    """Validate one manifest letter record and return its audio ID."""
    lid = item["letter/id"]
    assert item["letter/upper"] == spec["upper"]
    assert item["letter/lower"] == spec["lower"]
    assert item["letter/cursive"] == spec["cursive"]
    assert str(item["letter/cursive-hex"]).lower() == spec["cursive_hex"]
    assert item["letter/piece-id"] == spec["piece_id"]
    sx0, sy0, sx1, sy1 = item["letter/sub-region"]
    assert 0.0 <= sx0 < sx1 <= board_size and 0.0 <= sy0 < sy1 <= board_size
    norm_words = [strip_accents_lower(w) for w in item["letter/words"]]
    assert norm_words and all(w.startswith(lid.lower()) for w in norm_words)
    anchors = [strip_accents_lower(a) for a in spec["anchor_words"]]
    assert any(any(a in w for w in norm_words) for a in anchors)
    audio_id = str(item["letter/audio-id"])
    assert audio_id.strip() != ""
    return audio_id
